package com.chase.recorder.model;

import com.fasterxml.jackson.annotation.JsonCreator;
import com.fasterxml.jackson.annotation.JsonValue;

/** Lifecycle state of a recording session. Serializes to the lowercase values used by the original API. */
public enum RecordingStatus {
    IDLE("idle"),
    AUTHENTICATING("authenticating"),
    RECORDING("recording"),
    NAVIGATING("navigating"),
    COMPLETED("completed"),
    ERROR("error");

    private final String value;

    RecordingStatus(String value) {
        this.value = value;
    }

    @JsonValue
    public String getValue() {
        return value;
    }

    @JsonCreator
    public static RecordingStatus fromValue(String value) {
        for (RecordingStatus s : values()) {
            if (s.value.equals(value)) {
                return s;
            }
        }
        throw new IllegalArgumentException("Unknown RecordingStatus: " + value);
    }
}
