package com.chase.recorder.service.capture;

import com.chase.recorder.config.RecorderProperties;
import com.chase.recorder.model.CallType;
import com.chase.recorder.model.CapturedCall;
import com.microsoft.playwright.Page;
import com.microsoft.playwright.Request;
import com.microsoft.playwright.Response;
import com.microsoft.playwright.options.Timing;
import lombok.extern.slf4j.Slf4j;

import java.time.Instant;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.function.Consumer;
import java.util.regex.Pattern;

/**
 * Captures XHR/fetch network traffic during page navigation.
 * <p>
 * Uses Playwright's response event for passive capture (no request modification).
 * The response handler fires on the Playwright thread; reads of the captured list
 * happen on request threads, so all access is synchronized.
 */
@Slf4j
public class NetworkInterceptor {

    private final List<CapturedCall> captured = new ArrayList<>();
    private final List<Pattern> capturePatterns;
    private final List<Pattern> ignorePatterns;

    private Page page;
    private Consumer<Response> handler;
    private volatile boolean recording = false;

    public NetworkInterceptor(RecorderProperties props) {
        this.capturePatterns = props.getCapturePatterns().stream().map(Pattern::compile).toList();
        this.ignorePatterns = props.getIgnorePatterns().stream().map(Pattern::compile).toList();
    }

    public synchronized List<CapturedCall> capturedCalls() {
        return new ArrayList<>(captured);
    }

    public synchronized int totalCaptured() {
        return captured.size();
    }

    public synchronized Map<String, Integer> callsByType() {
        Map<String, Integer> counts = new LinkedHashMap<>();
        for (CapturedCall call : captured) {
            String key = call.callType().getValue();
            counts.merge(key, 1, Integer::sum);
        }
        return counts;
    }

    /** Return the calls captured after the given index (newly captured during an operation). */
    public synchronized List<CapturedCall> capturedSince(int fromIndex) {
        if (fromIndex >= captured.size()) {
            return new ArrayList<>();
        }
        return new ArrayList<>(captured.subList(fromIndex, captured.size()));
    }

    public synchronized void clear() {
        captured.clear();
    }

    private synchronized void add(CapturedCall call) {
        captured.add(call);
    }

    /** Attach the interceptor to a page. Must be called on the Playwright thread. */
    public void attach(Page page) {
        this.page = page;
        this.handler = this::onResponse;
        page.onResponse(handler);
        this.recording = true;
    }

    /** Stop recording. Must be called on the Playwright thread. */
    public void detach() {
        this.recording = false;
        if (page != null && handler != null) {
            page.offResponse(handler);
        }
    }

    private boolean shouldCapture(String url) {
        for (Pattern p : ignorePatterns) {
            if (p.matcher(url).find()) {
                return false;
            }
        }
        if (capturePatterns.isEmpty()) {
            return true;
        }
        return capturePatterns.stream().anyMatch(p -> p.matcher(url).find());
    }

    private CallType classifyCall(String url) {
        String lower = url.toLowerCase();
        if (lower.contains("/svc/") || lower.contains("/web-api/")) {
            return CallType.SERVICE;
        } else if (lower.contains("/content/")) {
            return CallType.CONTENT;
        } else if (lower.contains("/split/") || lower.contains("optimizely")) {
            return CallType.SPLIT;
        } else if (lower.contains("/api/")) {
            return CallType.API;
        }
        return CallType.OTHER;
    }

    private void onResponse(Response response) {
        if (!recording) {
            return;
        }

        Request request = response.request();
        String url = request.url();

        // Only capture XHR and fetch resource types.
        String resourceType = request.resourceType();
        if (!"xhr".equals(resourceType) && !"fetch".equals(resourceType)) {
            return;
        }

        if (!shouldCapture(url)) {
            return;
        }

        try {
            Map<String, String> reqHeaders = new LinkedHashMap<>(request.headers());
            String reqBody = request.postData();
            Map<String, String> respHeaders = new LinkedHashMap<>(response.headers());

            String respBody;
            try {
                respBody = response.text();
            } catch (Exception e) {
                respBody = null;
            }

            Double durationMs = null;
            try {
                Timing timing = request.timing();
                if (timing != null && timing.responseEnd > 0) {
                    durationMs = timing.responseEnd - timing.startTime;
                }
            } catch (Exception ignored) {
                // timing not always available
            }

            CapturedCall call = new CapturedCall(
                    UUID.randomUUID().toString().substring(0, 8),
                    Instant.now(),
                    classifyCall(url),
                    request.method(),
                    url,
                    reqHeaders,
                    reqBody,
                    response.status(),
                    respHeaders,
                    respBody,
                    durationMs
            );

            add(call);

        } catch (Exception e) {
            // Don't let capture errors break the recording.
            log.warn("[NetworkInterceptor] Failed to capture {}: {}", url, e.toString());
        }
    }
}
