package com.chase.recorder.model;

import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;

import java.util.List;

/** Navigate to a URL (full or relative to base-url) and record intercepted calls. */
public record NavigateRequest(
        @NotBlank(message = "url is required") String url,
        Integer waitAfterMs,
        @Valid List<PageAction> actions
) {
    public NavigateRequest {
        if (waitAfterMs == null) {
            waitAfterMs = 5000;
        }
    }
}
