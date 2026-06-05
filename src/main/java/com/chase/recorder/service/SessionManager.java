package com.chase.recorder.service;

import com.chase.recorder.config.RecorderProperties;
import com.chase.recorder.exception.NoActiveSessionException;
import com.chase.recorder.model.RecordingStatus;
import com.chase.recorder.service.browser.BrowserManager;
import com.chase.recorder.service.storage.RecordingStore;
import com.fasterxml.jackson.databind.ObjectMapper;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;

/**
 * Manages the single active recording session — only one session can be active
 * (RECORDING) at a time.
 */
@Service
@RequiredArgsConstructor
public class SessionManager {

    private final BrowserManager browserManager;
    private final RecorderProperties props;
    private final ObjectMapper mapper;
    private final RecordingStore store;

    private volatile RecordingSession session;

    public RecordingSession activeSession() {
        return session;
    }

    /** Return the active session, or throw {@link NoActiveSessionException} (mapped to 409) if none is active. */
    public RecordingSession requireActiveSession() {
        RecordingSession s = session;
        if (s == null
                || s.currentStatus() == RecordingStatus.IDLE
                || s.currentStatus() == RecordingStatus.COMPLETED) {
            throw new NoActiveSessionException();
        }
        return s;
    }

    public synchronized RecordingSession createSession() {
        // Reject if a session exists in any non-terminal state. Because this method is
        // synchronized and login() flips the new session to AUTHENTICATING immediately,
        // this closes the race where two concurrent /session/start calls could each
        // create a session and clobber the first.
        if (session != null
                && session.currentStatus() != RecordingStatus.COMPLETED
                && session.currentStatus() != RecordingStatus.ERROR) {
            throw new IllegalStateException(
                    "A recording session is already active. Stop it first with POST /api/v1/session/stop");
        }
        session = new RecordingSession(browserManager, props, mapper, store);
        return session;
    }

    public void clear() {
        session = null;
    }
}
