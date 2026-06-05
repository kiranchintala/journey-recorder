package com.chase.recorder.model;

import jakarta.validation.Valid;

import java.util.ArrayList;
import java.util.List;

/** A single step in a multi-step journey. */
public record JourneyStep(
        String url,
        @Valid List<PageAction> actions,
        Integer waitAfterMs,
        String label
) {
    public JourneyStep {
        if (actions == null) {
            actions = new ArrayList<>();
        }
        if (waitAfterMs == null) {
            waitAfterMs = 3000;
        }
        if (label == null || label.isBlank()) {
            label = "step";
        }
    }
}
