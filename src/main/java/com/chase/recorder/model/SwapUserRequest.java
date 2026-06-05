package com.chase.recorder.model;

import jakarta.validation.constraints.NotBlank;

/** Switch to a different user mid-session (log out, re-authenticate). */
public record SwapUserRequest(
        @NotBlank(message = "username is required") String username,
        @NotBlank(message = "password is required") String password,
        Boolean preserveRecordings
) {
    public SwapUserRequest {
        if (preserveRecordings == null) {
            preserveRecordings = true;
        }
    }
}
