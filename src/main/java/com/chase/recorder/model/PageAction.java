package com.chase.recorder.model;

import jakarta.validation.constraints.NotBlank;

/**
 * A single UI action to perform on the page.
 * {@code action} is one of: click, fill, select, wait, screenshot.
 */
public record PageAction(
        @NotBlank(message = "action is required") String action,
        String selector,
        String value,
        Integer waitMs
) {
}
