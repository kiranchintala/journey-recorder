package com.chase.recorder.model;

import java.util.List;
import java.util.Map;

/** Summary returned after a flush or when a recording session completes. */
public record RecordingSummary(
        String sessionId,
        int totalCalls,
        int stubsGenerated,
        Map<String, Integer> callsByType,
        String outputDirectory,
        List<String> stubFiles,
        double durationSeconds
) {
}
