package com.chase.recorder.service;

import com.chase.recorder.config.RecorderProperties;
import com.chase.recorder.model.CapturedCall;
import com.chase.recorder.model.JourneyRequest;
import com.chase.recorder.model.JourneyStep;
import com.chase.recorder.model.LoginRequest;
import com.chase.recorder.model.NavigateRequest;
import com.chase.recorder.model.OverrideFieldRequest;
import com.chase.recorder.model.PageAction;
import com.chase.recorder.model.RecordingStatus;
import com.chase.recorder.model.RecordingSummary;
import com.chase.recorder.model.SessionStatus;
import com.chase.recorder.model.SwapUserRequest;
import com.chase.recorder.model.WireMockStub;
import com.chase.recorder.service.browser.BrowserManager;
import com.chase.recorder.service.capture.NetworkInterceptor;
import com.chase.recorder.service.storage.RecordingId;
import com.chase.recorder.service.storage.RecordingStore;
import com.chase.recorder.service.storage.SaveResult;
import com.chase.recorder.service.wiremock.WireMockGenerator;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.microsoft.playwright.BrowserContext;
import com.microsoft.playwright.Frame;
import com.microsoft.playwright.Locator;
import com.microsoft.playwright.Page;
import com.microsoft.playwright.options.LoadState;
import com.microsoft.playwright.options.WaitForSelectorState;
import com.microsoft.playwright.options.WaitUntilState;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;

import java.nio.file.Paths;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.UUID;
import java.util.stream.Collectors;

/**
 * Orchestrates a single recording session: login → navigate → capture → generate
 * stubs → dump to disk.
 * <p>
 * Every Playwright interaction is dispatched onto {@link BrowserManager}'s single
 * dedicated thread. A method runs at most one such dispatch and never nests one
 * inside another (which would deadlock the single-threaded executor).
 */
@Slf4j
@RequiredArgsConstructor
public class RecordingSession {

    private static final DateTimeFormatter RUN_ID_FORMAT =
            DateTimeFormatter.ofPattern("yyyyMMdd-HHmmss").withZone(ZoneOffset.UTC);

    private final BrowserManager browserManager;
    private final RecorderProperties props;
    private final ObjectMapper mapper;
    private final RecordingStore store;

    private final String sessionId = UUID.randomUUID().toString().substring(0, 12);
    private volatile RecordingStatus status = RecordingStatus.IDLE;
    private Instant startedAt;

    private BrowserContext context;
    private Page page;
    private NetworkInterceptor interceptor;
    private WireMockGenerator generator;
    private RecordingId recordingId;

    private String requester;
    private String lob;
    private String activeUser;
    private final List<String> allWrittenFiles = new ArrayList<>();

    public RecordingStatus currentStatus() {
        return status;
    }

    /** Build the current session state. */
    public SessionStatus snapshot() {
        String currentUrl = null;
        if (page != null) {
            currentUrl = browserManager.call(() -> page.url());
        }
        return new SessionStatus(
                sessionId,
                status,
                currentUrl,
                requester,
                lob,
                interceptor != null ? interceptor.totalCaptured() : 0,
                interceptor != null ? interceptor.callsByType() : new LinkedHashMap<>(),
                recordingId != null ? store.describeLocation(recordingId) : null,
                activeUser,
                startedAt
        );
    }

    /**
     * Start a new recording session. The user authenticates themselves in the headed
     * Chrome window; we open the page, attach the interceptor, and capture everything
     * that follows until {@code stop()}.
     */
    public SessionStatus login(LoginRequest req) {
        this.startedAt = Instant.now();
        this.requester = req.requester();
        this.lob = req.lob();
        this.activeUser = null;
        String baseLabel = req.sessionLabel() != null ? req.sessionLabel() : sessionId;
        String runId = RUN_ID_FORMAT.format(startedAt);
        this.recordingId = RecordingId.sanitized(req.lob(), req.requester(), baseLabel + "__" + runId);
        this.status = RecordingStatus.AUTHENTICATING;

        try {
            // 1. Reserve the recording id so a long session doesn't fail at save time.
            store.reserve(recordingId);

            // 2. Isolated browser context (dispatches to the Playwright thread itself).
            this.context = browserManager.createContext();

            // 3. New page + interceptor — captures from this point on.
            this.interceptor = new NetworkInterceptor(props);
            browserManager.run(() -> {
                this.page = context.newPage();
                page.setDefaultTimeout(props.getNavigationTimeout());
                interceptor.attach(page);
            });

            // 4. Pure stub generator; persistence is the store's job.
            this.generator = new WireMockGenerator(
                    props, mapper, recordingId.lob(), recordingId.requester());

            // 5. Land on the login URL; no credentials are filled — the user logs in.
            browserManager.run(() -> page.navigate(props.getLoginUrl(),
                    new Page.NavigateOptions().setWaitUntil(WaitUntilState.DOMCONTENTLOADED)));

            this.status = RecordingStatus.RECORDING;
            return snapshot();

        } catch (Exception e) {
            this.status = RecordingStatus.ERROR;
            // Best-effort cleanup so a failed start doesn't leak the browser context.
            if (context != null) {
                try {
                    browserManager.run(() -> context.close());
                } catch (Exception ignored) {
                    // already failing — nothing more to do
                }
            }
            throw new RuntimeException("Could not start recording: " + rootMessage(e), e);
        }
    }

    /** Navigate to a URL and return the calls captured during this navigation. */
    public List<CapturedCall> navigate(NavigateRequest req) {
        if (status != RecordingStatus.RECORDING) {
            throw new RuntimeException("Cannot navigate — session status is " + status.getValue());
        }

        int before = interceptor.totalCaptured();
        status = RecordingStatus.NAVIGATING;

        try {
            String url = req.url();
            if (url.startsWith("/")) {
                url = props.getBaseUrl() + url;
            }
            final String target = url;

            browserManager.run(() -> {
                page.navigate(target, new Page.NavigateOptions().setWaitUntil(WaitUntilState.NETWORKIDLE));
                if (req.actions() != null) {
                    executeActions(req.actions());
                }
                page.waitForTimeout(req.waitAfterMs());
            });

            status = RecordingStatus.RECORDING;
            return interceptor.capturedSince(before);

        } catch (Exception e) {
            status = RecordingStatus.RECORDING; // recoverable
            throw new RuntimeException("Navigation failed: " + rootMessage(e), e);
        }
    }

    /** Override a field on the current page, optionally submit, and return new calls. */
    public List<CapturedCall> overrideField(OverrideFieldRequest req) {
        if (status != RecordingStatus.RECORDING) {
            throw new RuntimeException("Cannot override — session status is " + status.getValue());
        }

        int before = interceptor.totalCaptured();

        try {
            browserManager.run(() -> {
                if (Boolean.TRUE.equals(req.clearFirst())) {
                    page.fill(req.selector(), "");
                }
                page.fill(req.selector(), req.newValue());

                if (Boolean.TRUE.equals(req.submitAfter()) && req.submitSelector() != null) {
                    page.click(req.submitSelector());
                    page.waitForLoadState(LoadState.NETWORKIDLE);
                    page.waitForTimeout(3000);
                }
            });
            return interceptor.capturedSince(before);

        } catch (Exception e) {
            throw new RuntimeException("Field override failed: " + rootMessage(e), e);
        }
    }

    /** Switch to a different user by logging out and re-authenticating. */
    public SessionStatus swapUser(SwapUserRequest req) {
        if (!Boolean.TRUE.equals(req.preserveRecordings())) {
            interceptor.clear();
        }

        this.activeUser = req.username();
        this.status = RecordingStatus.AUTHENTICATING;

        try {
            browserManager.run(() -> {
                // Attempt logout (page may vary — ignore failures).
                try {
                    page.navigate(props.getBaseUrl() + "/web/auth/logonbox",
                            new Page.NavigateOptions().setWaitUntil(WaitUntilState.NETWORKIDLE));
                } catch (Exception ignored) {
                    // logout page may vary
                }

                // Clear cookies for a fresh session.
                context.clearCookies();

                // Re-login.
                page.navigate(props.getLoginUrl(),
                        new Page.NavigateOptions().setWaitUntil(WaitUntilState.DOMCONTENTLOADED));
                Frame logon = waitForFrame("logonbox", 30);
                if (logon == null) {
                    String seen = page.frames().stream()
                            .map(f -> f.name() == null || f.name().isEmpty() ? "(top)" : f.name())
                            .collect(Collectors.joining(", ", "[", "]"));
                    throw new RuntimeException("logonbox iframe not found. Frames seen: " + seen);
                }
                Locator userField = logon.locator("#userId-input-field-input");
                Locator passField = logon.locator("#password-input-field-input");
                userField.waitFor(new Locator.WaitForOptions()
                        .setState(WaitForSelectorState.VISIBLE).setTimeout(15000));
                userField.click();
                userField.pressSequentially(req.username(),
                        new Locator.PressSequentiallyOptions().setDelay(50));
                passField.click();
                passField.pressSequentially(req.password(),
                        new Locator.PressSequentiallyOptions().setDelay(50));
                logon.locator("#signin-button").click();
                page.waitForLoadState(LoadState.NETWORKIDLE);
                page.waitForTimeout(props.getDefaultWait());
            });

            this.status = RecordingStatus.RECORDING;
            return snapshot();

        } catch (Exception e) {
            this.status = RecordingStatus.ERROR;
            throw new RuntimeException("User swap failed: " + rootMessage(e), e);
        }
    }

    /** Execute a multi-step journey and return all calls captured during it. */
    public List<CapturedCall> executeJourney(JourneyRequest req) {
        if (status != RecordingStatus.RECORDING) {
            throw new RuntimeException("Cannot execute journey — session status is " + status.getValue());
        }

        int before = interceptor.totalCaptured();

        browserManager.run(() -> {
            int i = 0;
            for (JourneyStep step : req.steps()) {
                i++;
                log.info("[Journey] Step {}/{}: {}", i, req.steps().size(), step.label());

                if (step.url() != null) {
                    String url = step.url().startsWith("/") ? props.getBaseUrl() + step.url() : step.url();
                    page.navigate(url, new Page.NavigateOptions().setWaitUntil(WaitUntilState.NETWORKIDLE));
                }
                if (step.actions() != null && !step.actions().isEmpty()) {
                    executeActions(step.actions());
                }
                page.waitForTimeout(step.waitAfterMs());
            }
        });

        return interceptor.capturedSince(before);
    }

    /** Generate WireMock stubs from all captured calls and persist via the store (does NOT end the session). */
    public RecordingSummary flushStubs() {
        List<CapturedCall> calls = interceptor.capturedCalls();
        List<WireMockStub> stubs = generator.generateAll(calls);
        SaveResult result = store.save(recordingId, stubs);
        allWrittenFiles.addAll(result.savedFilenames());

        double elapsed = Duration.between(startedAt, Instant.now()).toMillis() / 1000.0;
        List<String> stubFiles = stubs.stream().map(WireMockStub::filename).toList();

        return new RecordingSummary(
                sessionId,
                calls.size(),
                stubs.size(),
                interceptor.callsByType(),
                result.outputLocation(),
                stubFiles,
                elapsed
        );
    }

    /** Flush remaining stubs, close the browser context, and end the session. */
    public RecordingSummary stop() {
        try {
            return flushStubs();
        } finally {
            // Always tear down the browser and end the session, even if flushing failed —
            // otherwise the browser would leak and the session would stay wedged as active.
            this.status = RecordingStatus.COMPLETED;
            browserManager.run(() -> {
                if (interceptor != null) {
                    interceptor.detach();
                }
                if (context != null) {
                    context.close();
                }
            });
        }
    }

    /** Take a full-page screenshot of the current page. */
    public byte[] takeScreenshot() {
        if (page == null) {
            throw new RuntimeException("No active page");
        }
        return browserManager.call(() ->
                page.screenshot(new Page.ScreenshotOptions().setFullPage(true)));
    }

    // ── helpers (run on the Playwright thread inside an enclosing dispatch) ──────

    /** Poll Playwright's frame list until a named frame appears. */
    private Frame waitForFrame(String name, double timeoutSeconds) {
        long deadline = System.currentTimeMillis() + (long) (timeoutSeconds * 1000);
        while (System.currentTimeMillis() < deadline) {
            Frame frame = page.frame(name);
            if (frame != null) {
                return frame;
            }
            page.waitForTimeout(500);
        }
        return null;
    }

    private void executeActions(List<PageAction> actions) {
        for (PageAction action : actions) {
            switch (action.action()) {
                case "click" -> page.click(action.selector());
                case "fill" -> page.fill(action.selector(), action.value() != null ? action.value() : "");
                case "select" -> page.selectOption(action.selector(), action.value());
                case "wait" -> page.waitForTimeout(action.waitMs() != null ? action.waitMs() : 1000);
                case "screenshot" -> page.screenshot(new Page.ScreenshotOptions().setPath(
                        Paths.get(action.value() != null ? action.value() : "screenshot_" + sessionId + ".png")));
                default -> log.warn("[Actions] Unknown action: {}", action.action());
            }
        }
    }

    private static String rootMessage(Throwable e) {
        String msg = e.getMessage();
        return msg != null ? msg : e.toString();
    }
}
