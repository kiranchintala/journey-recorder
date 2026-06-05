package com.chase.recorder.config;

import lombok.Getter;
import lombok.Setter;
import org.springframework.boot.context.properties.ConfigurationProperties;

import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.ArrayList;
import java.util.List;

/**
 * Application settings, bound from {@code recorder.*} in application.yml and
 * overridable via {@code RECORDER_*} environment variables (Spring relaxed binding).
 */
@Getter
@Setter
@ConfigurationProperties(prefix = "recorder")
public class RecorderProperties {

    /** Target environment base URL. */
    private String baseUrl = "https://secure.chase.com";

    /** Landing page the recorder opens so the user can log in themselves. */
    private String loginUrl = "https://secure.chase.com/web/auth/dashboard";

    /** Root directory for WireMock stub output, relative to the process CWD. */
    private String recordingsRoot = "./recordings";

    /** Run Chromium headless. */
    private boolean headless = true;

    /** Delay between Playwright actions (ms). */
    private int slowMo = 100;

    private int viewportWidth = 1920;
    private int viewportHeight = 1080;

    /** Page-load / action timeout (ms). */
    private int navigationTimeout = 60_000;

    /** Default settle time after navigation (ms). */
    private int defaultWait = 5_000;

    private int wiremockPriority = 5;
    private int wiremockStatusDefault = 200;

    /** URL regexes to capture. Empty = capture all XHR/fetch. */
    private List<String> capturePatterns = new ArrayList<>();

    /** URL regexes to ignore (static assets, analytics, etc.). */
    private List<String> ignorePatterns = new ArrayList<>();

    // ── Platform configuration (see DESIGN.md) ────────────────────────────
    // These nested groups define the contract for the multi-tenant platform.
    // Defaults keep the recorder running in single-user / local-disk mode.

    private final Storage storage = new Storage();
    private final Central central = new Central();
    private final Replay replay = new Replay();
    private final Sso sso = new Sso();
    private final StaticSite staticSite = new StaticSite();

    /**
     * Recordings root as a normalized path. Kept relative (e.g. {@code ./recordings}
     * normalizes to {@code recordings}) so {@code output_directory} strings resolve
     * against the process working directory.
     */
    public Path recordingsRootPath() {
        return Paths.get(recordingsRoot).normalize();
    }

    /** Selects which {@code RecordingStore} implementation is active. */
    @Getter @Setter
    public static class Storage {
        /** {@code local} (default — disk) or {@code remote} (central server). */
        private String mode = "local";
    }

    /** Centralized recording store the remote implementation talks to (Phase P2). */
    @Getter @Setter
    public static class Central {
        /** Base URL of the centralized mock server. Required when storage.mode=remote. */
        private String url = "";
        /** Service-account client id for service-to-service auth. */
        private String clientId = "";
    }

    /** Replay-session behavior (Phase P3). */
    @Getter @Setter
    public static class Replay {
        /** TTL of a replay token (seconds). */
        private int tokenTtlSeconds = 3600;
    }

    /** Enterprise SSO (Phase P1). */
    @Getter @Setter
    public static class Sso {
        /** OIDC issuer URI from the enterprise IdP. */
        private String issuerUri = "";
    }

    /** Chase static UI deployment (Phase P3). */
    @Getter @Setter
    public static class StaticSite {
        /** Base URL of the Chase static UI in private cloud, used as the replay landing page. */
        private String url = "";
    }
}
