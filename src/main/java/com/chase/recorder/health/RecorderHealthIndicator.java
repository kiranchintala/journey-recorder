package com.chase.recorder.health;

import com.chase.recorder.service.RecordingSession;
import com.chase.recorder.service.SessionManager;
import com.chase.recorder.service.browser.BrowserManager;
import lombok.RequiredArgsConstructor;
import org.springframework.boot.actuate.health.Health;
import org.springframework.boot.actuate.health.HealthIndicator;
import org.springframework.stereotype.Component;

/**
 * Surfaces recorder readiness at {@code /actuator/health}: the app is healthy only once
 * Chromium has launched. Also reports the current session state for operators.
 */
@Component
@RequiredArgsConstructor
public class RecorderHealthIndicator implements HealthIndicator {

    private final BrowserManager browserManager;
    private final SessionManager sessionManager;

    @Override
    public Health health() {
        boolean browserReady = browserManager.isReady();
        RecordingSession session = sessionManager.activeSession();
        String sessionState = session != null ? session.currentStatus().getValue() : "none";

        Health.Builder builder = browserReady ? Health.up() : Health.down();
        return builder
                .withDetail("browserReady", browserReady)
                .withDetail("activeSession", sessionState)
                .build();
    }
}
