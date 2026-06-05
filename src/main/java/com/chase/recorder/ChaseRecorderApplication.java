package com.chase.recorder;

import com.chase.recorder.config.RecorderProperties;
import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.boot.context.properties.EnableConfigurationProperties;

/**
 * Chase Service Recorder — Spring Boot + Playwright.
 * <p>
 * Automates authenticated navigation through pre-prod Chase environments, intercepts
 * XHR/fetch calls, and dumps them as WireMock-compatible JSON stubs organized by
 * requester/LOB.
 */
@SpringBootApplication
@EnableConfigurationProperties(RecorderProperties.class)
public class ChaseRecorderApplication {

    public static void main(String[] args) {
        SpringApplication.run(ChaseRecorderApplication.class, args);
    }
}
