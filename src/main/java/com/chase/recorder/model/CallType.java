package com.chase.recorder.model;

import com.fasterxml.jackson.annotation.JsonCreator;
import com.fasterxml.jackson.annotation.JsonValue;

/** Classification of an intercepted network call, derived from its URL. */
public enum CallType {
    SERVICE("service"),
    CONTENT("content"),
    SPLIT("split"),
    API("api"),
    OTHER("other");

    private final String value;

    CallType(String value) {
        this.value = value;
    }

    @JsonValue
    public String getValue() {
        return value;
    }

    @JsonCreator
    public static CallType fromValue(String value) {
        for (CallType t : values()) {
            if (t.value.equals(value)) {
                return t;
            }
        }
        throw new IllegalArgumentException("Unknown CallType: " + value);
    }
}
