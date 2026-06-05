package com.chase.recorder.service.storage;

/**
 * Identifies a recording within whichever {@link RecordingStore} backs the platform.
 * <p>
 * The components are pre-sanitized to a filesystem- and URL-friendly form so the same
 * id round-trips identically between local disk and a remote central server.
 */
public record RecordingId(String lob, String requester, String sessionLabel) {

    /** Sanitize each component to {@code [a-zA-Z0-9_\-]} and build the id. */
    public static RecordingId sanitized(String lob, String requester, String sessionLabel) {
        return new RecordingId(sanitize(lob), sanitize(requester), sanitize(sessionLabel));
    }

    private static String sanitize(String s) {
        return s.strip().toLowerCase().replaceAll("[^a-zA-Z0-9_\\-]", "_");
    }
}
