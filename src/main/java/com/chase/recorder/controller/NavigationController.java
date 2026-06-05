package com.chase.recorder.controller;

import com.chase.recorder.exception.ApiException;
import com.chase.recorder.model.CapturedCall;
import com.chase.recorder.model.JourneyRequest;
import com.chase.recorder.model.NavigateRequest;
import com.chase.recorder.model.OverrideFieldRequest;
import com.chase.recorder.model.SessionStatus;
import com.chase.recorder.model.SwapUserRequest;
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

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** Navigation, override, user-swap and screenshot endpoints. */
@RestController
@RequestMapping("/api/v1")
@RequiredArgsConstructor
public class NavigationController {

    private final SessionManager sessionManager;

    /** Navigate to a URL and capture all service/content/split calls. */
    @PostMapping("/navigate")
    public Map<String, Object> navigate(@Valid @RequestBody NavigateRequest req) {
        RecordingSession session = sessionManager.requireActiveSession();
        try {
            List<CapturedCall> newCalls = session.navigate(req);
            Map<String, Object> body = new LinkedHashMap<>();
            body.put("calls_captured", newCalls.size());
            body.put("calls", newCalls);
            body.put("session", session.snapshot());
            return body;
        } catch (ApiException e) {
            throw e;
        } catch (RuntimeException e) {
            throw new ApiException(HttpStatus.BAD_REQUEST, e.getMessage());
        }
    }

    /** Execute a multi-step user journey and capture all network calls. */
    @PostMapping("/journey")
    public Map<String, Object> executeJourney(@Valid @RequestBody JourneyRequest req) {
        RecordingSession session = sessionManager.requireActiveSession();
        try {
            List<CapturedCall> newCalls = session.executeJourney(req);
            Map<String, Object> body = new LinkedHashMap<>();
            body.put("journey", req.journeyName());
            body.put("steps_executed", req.steps() != null ? req.steps().size() : 0);
            body.put("calls_captured", newCalls.size());
            body.put("calls", newCalls);
            body.put("session", session.snapshot());
            return body;
        } catch (ApiException e) {
            throw e;
        } catch (RuntimeException e) {
            throw new ApiException(HttpStatus.BAD_REQUEST, e.getMessage());
        }
    }

    /** Override a field on the current page, optionally submit, and capture resulting calls. */
    @PostMapping("/override")
    public Map<String, Object> overrideField(@Valid @RequestBody OverrideFieldRequest req) {
        RecordingSession session = sessionManager.requireActiveSession();
        try {
            List<CapturedCall> newCalls = session.overrideField(req);
            Map<String, Object> body = new LinkedHashMap<>();
            body.put("field_overridden", req.selector());
            body.put("new_value", req.newValue());
            body.put("calls_captured", newCalls.size());
            body.put("calls", newCalls);
            return body;
        } catch (ApiException e) {
            throw e;
        } catch (RuntimeException e) {
            throw new ApiException(HttpStatus.BAD_REQUEST, e.getMessage());
        }
    }

    /** Log out the current user and log in with new credentials. */
    @PostMapping("/swap-user")
    public SessionStatus swapUser(@Valid @RequestBody SwapUserRequest req) {
        RecordingSession session = sessionManager.requireActiveSession();
        try {
            return session.swapUser(req);
        } catch (ApiException e) {
            throw e;
        } catch (RuntimeException e) {
            throw new ApiException(HttpStatus.BAD_REQUEST, e.getMessage());
        }
    }

    /** Capture a screenshot of the current page state (hex-encoded). */
    @GetMapping("/screenshot")
    public Map<String, Object> takeScreenshot() {
        RecordingSession session = sessionManager.requireActiveSession();
        try {
            byte[] img = session.takeScreenshot();
            return Map.of("screenshot", toHex(img));
        } catch (ApiException e) {
            throw e;
        } catch (Exception e) {
            throw new ApiException(HttpStatus.INTERNAL_SERVER_ERROR, e.getMessage());
        }
    }

    private static String toHex(byte[] bytes) {
        StringBuilder sb = new StringBuilder(bytes.length * 2);
        for (byte b : bytes) {
            sb.append(String.format("%02x", b));
        }
        return sb.toString();
    }
}
