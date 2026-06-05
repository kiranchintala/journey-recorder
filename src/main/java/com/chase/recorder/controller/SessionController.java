package com.chase.recorder.controller;

import com.chase.recorder.exception.ApiException;
import com.chase.recorder.model.LoginRequest;
import com.chase.recorder.model.RecordingSummary;
import com.chase.recorder.model.SessionStatus;
import com.chase.recorder.service.RecordingSession;
import com.chase.recorder.service.SessionManager;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/** Session lifecycle endpoints. */
@RestController
@RequestMapping("/api/v1")
@RequiredArgsConstructor
public class SessionController {

    private final SessionManager sessionManager;

    /** Start a new recording session (opens the browser; user logs in themselves). */
    @PostMapping("/session/start")
    public SessionStatus startSession(@Valid @RequestBody LoginRequest req) {
        try {
            RecordingSession session = sessionManager.createSession();
            return session.login(req);
        } catch (ApiException e) {
            throw e;
        } catch (RuntimeException e) {
            throw new ApiException(HttpStatus.BAD_REQUEST, e.getMessage());
        }
    }

    /** Get the current session state. */
    @GetMapping("/session/status")
    public SessionStatus sessionStatus() {
        return sessionManager.requireActiveSession().snapshot();
    }

    /** Stop the active session, flushing all captured calls as WireMock stubs. */
    @PostMapping("/session/stop")
    public RecordingSummary stopSession() {
        RecordingSession session = sessionManager.requireActiveSession();
        try {
            return session.stop();
        } catch (ApiException e) {
            throw e;
        } catch (Exception e) {
            throw new ApiException(HttpStatus.INTERNAL_SERVER_ERROR, e.getMessage());
        } finally {
            // Always release the session — even if flushing failed, stop() has torn
            // down the browser and the session must not stay wedged as "active".
            sessionManager.clear();
        }
    }

    /** Write current captured calls to disk WITHOUT stopping the session (checkpoint). */
    @PostMapping("/session/flush")
    public RecordingSummary flushStubs() {
        RecordingSession session = sessionManager.requireActiveSession();
        try {
            return session.flushStubs();
        } catch (ApiException e) {
            throw e;
        } catch (Exception e) {
            throw new ApiException(HttpStatus.INTERNAL_SERVER_ERROR, e.getMessage());
        }
    }
}
