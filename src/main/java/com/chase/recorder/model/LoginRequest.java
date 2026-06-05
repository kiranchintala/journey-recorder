package com.chase.recorder.model;

import jakarta.validation.constraints.NotBlank;

/**
 * Session metadata for starting a recording session.
 * <p>
 * The recorder does not handle credentials — the user logs in themselves in the
 * headed Chrome window. Capture is passive from session start.
 */
public record LoginRequest(
        @NotBlank(message = "requester is required") String requester,
        String lob,
        String sessionLabel
) {
    public LoginRequest {
        if (lob == null || lob.isBlank()) {
            lob = "default";
        }
    }
}
