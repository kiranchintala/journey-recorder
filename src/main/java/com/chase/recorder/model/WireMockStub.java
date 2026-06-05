package com.chase.recorder.model;

import java.util.Map;

/** A generated WireMock mapping plus the filename it should be written under. */
public record WireMockStub(
        String filename,
        Map<String, Object> mapping
) {
}
