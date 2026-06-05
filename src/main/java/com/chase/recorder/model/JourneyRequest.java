package com.chase.recorder.model;

import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotEmpty;

import java.util.List;

/** Execute a full multi-step user journey. */
public record JourneyRequest(
        @NotBlank(message = "journey_name is required") String journeyName,
        @NotEmpty(message = "steps must not be empty") @Valid List<JourneyStep> steps
) {
}
