package com.chase.recorder.model;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;

/** Override a field value on the current page, optionally submitting the form. */
public record OverrideFieldRequest(
        @NotBlank(message = "selector is required") String selector,
        @NotNull(message = "new_value is required") String newValue,
        Boolean clearFirst,
        Boolean submitAfter,
        String submitSelector
) {
    public OverrideFieldRequest {
        if (clearFirst == null) {
            clearFirst = true;
        }
        if (submitAfter == null) {
            submitAfter = false;
        }
    }
}
