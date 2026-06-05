package com.chase.recorder.model;

import java.time.Instant;
import java.util.Map;

/** A single intercepted network call. */
public record CapturedCall(
        String id,
        Instant timestamp,
        CallType callType,
        String method,
        String url,
        Map<String, String> requestHeaders,
        String requestBody,
        int responseStatus,
        Map<String, String> responseHeaders,
        String responseBody,
        Double durationMs
) {
}
