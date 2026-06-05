package com.chase.recorder.service.browser;

import com.chase.recorder.config.RecorderProperties;
import com.microsoft.playwright.Browser;
import com.microsoft.playwright.BrowserContext;
import com.microsoft.playwright.BrowserType;
import com.microsoft.playwright.Playwright;
import jakarta.annotation.PostConstruct;
import jakarta.annotation.PreDestroy;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;

import java.util.List;
import java.util.Map;
import java.util.concurrent.Callable;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * Owns the Playwright browser lifecycle.
 * <p>
 * Playwright for Java is synchronous and <strong>not thread-safe</strong>: a Playwright
 * object and everything it spawns (browser, contexts, pages) may only be touched by the
 * thread that created it. Tomcat dispatches each request on a different worker thread, so
 * every Playwright operation in this application is funnelled onto a single dedicated
 * thread via {@link #call(Callable)} / {@link #run(Runnable)}, which serializes all
 * Playwright access onto one thread.
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class BrowserManager {

    private final RecorderProperties props;

    /** The one and only thread allowed to touch Playwright objects. */
    private final ExecutorService playwrightThread =
            Executors.newSingleThreadExecutor(r -> {
                Thread t = new Thread(r, "playwright");
                t.setDaemon(true);
                return t;
            });

    private Playwright playwright;
    private Browser browser;

    /** True once Chromium has launched; read by the health indicator from other threads. */
    private volatile boolean ready = false;

    public boolean isReady() {
        return ready;
    }

    /** Run a Playwright operation on the dedicated thread and return its result. */
    public <T> T call(Callable<T> task) {
        try {
            return playwrightThread.submit(task).get();
        } catch (ExecutionException e) {
            Throwable cause = e.getCause();
            if (cause instanceof RuntimeException re) {
                throw re;
            }
            throw new RuntimeException(cause != null ? cause : e);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new RuntimeException("Interrupted while waiting on Playwright thread", e);
        }
    }

    /** Run a Playwright operation on the dedicated thread, ignoring the result. */
    public void run(Runnable task) {
        call(() -> {
            task.run();
            return null;
        });
    }

    @PostConstruct
    public void initialize() {
        run(() -> {
            // We launch system Chrome via channel("chrome"), so there is no need for
            // Playwright to download its bundled Chromium/Firefox/WebKit on first run.
            playwright = Playwright.create(new Playwright.CreateOptions()
                    .setEnv(Map.of("PLAYWRIGHT_SKIP_BROWSER_DOWNLOAD", "1")));
            browser = playwright.chromium().launch(new BrowserType.LaunchOptions()
                    .setHeadless(props.isHeadless())
                    .setSlowMo(props.getSlowMo())
                    .setChannel("chrome")
                    .setArgs(List.of(
                            "--disable-blink-features=AutomationControlled",
                            "--disable-features=IsolateOrigins,site-per-process",
                            "--no-sandbox",
                            "--start-maximized"
                    )));
        });
        ready = true;
        log.info("[BrowserManager] Chromium launched (headless={})", props.isHeadless());
    }

    /**
     * Create a new browser context with realistic fingerprints. Each recording session
     * gets its own context for cookie/session isolation.
     */
    public BrowserContext createContext() {
        return call(() -> {
            if (browser == null) {
                throw new IllegalStateException("Browser not initialized. Call initialize() first.");
            }

            // setViewportSize(null) lets the page render at the OS window size, which
            // combined with --start-maximized fills the screen.
            BrowserContext context = browser.newContext(new Browser.NewContextOptions()
                    .setViewportSize(null)
                    .setUserAgent("Mozilla/5.0 (Macintosh; Intel Mac OS X 10_15_7) "
                            + "AppleWebKit/537.36 (KHTML, like Gecko) "
                            + "Chrome/135.0.0.0 Safari/537.36")
                    .setLocale("en-US")
                    .setTimezoneId("America/New_York")
                    .setJavaScriptEnabled(true)
                    .setIgnoreHTTPSErrors(true)); // Pre-prod certs may be self-signed

            // Stealth scripts to reduce bot detection.
            context.addInitScript("""
                    // Override navigator.webdriver
                    Object.defineProperty(navigator, 'webdriver', { get: () => false });

                    // Override chrome runtime
                    window.chrome = { runtime: {} };

                    // Override permissions query
                    const originalQuery = window.navigator.permissions.query;
                    window.navigator.permissions.query = (parameters) =>
                        parameters.name === 'notifications'
                            ? Promise.resolve({ state: Notification.permission })
                            : originalQuery(parameters);

                    // Override plugins length
                    Object.defineProperty(navigator, 'plugins', {
                        get: () => [1, 2, 3, 4, 5],
                    });
                    """);

            return context;
        });
    }

    @PreDestroy
    public void shutdown() {
        ready = false;
        try {
            run(() -> {
                if (browser != null) {
                    browser.close();
                    browser = null;
                }
                if (playwright != null) {
                    playwright.close();
                    playwright = null;
                }
            });
        } finally {
            playwrightThread.shutdown();
        }
        log.info("[BrowserManager] Shutdown complete");
    }
}
