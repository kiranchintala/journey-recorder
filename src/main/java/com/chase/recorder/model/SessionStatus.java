package com.chase.recorder.model;

import java.time.Instant;
import java.util.Map;

/** Current state of the recording session. */
public record SessionStatus(
        String sessionId,
        RecordingStatus status,
        String currentUrl,
        String requester,
        String lob,
        int totalCaptured,
        Map<String, Integer> callsByType,
        String outputDirectory,
        String activeUser,
        Instant startedAt
) {
}
