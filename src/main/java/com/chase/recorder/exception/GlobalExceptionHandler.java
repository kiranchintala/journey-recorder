package com.chase.recorder.exception;

import lombok.extern.slf4j.Slf4j;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.validation.FieldError;
import org.springframework.web.bind.MethodArgumentNotValidException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;

import java.util.Map;
import java.util.stream.Collectors;

/** Renders exceptions as {@code {"detail": "..."}} response bodies. */
@Slf4j
@RestControllerAdvice
public class GlobalExceptionHandler {

    /** No active recording session → 409 (the web layer decides the status for this domain error). */
    @ExceptionHandler(NoActiveSessionException.class)
    public ResponseEntity<Map<String, String>> handleNoActiveSession(NoActiveSessionException ex) {
        return detail(HttpStatus.CONFLICT, ex.getMessage());
    }

    /** Application errors carrying their own status + detail (404, controller 400/500). */
    @ExceptionHandler(ApiException.class)
    public ResponseEntity<Map<String, String>> handleApi(ApiException ex) {
        return detail(ex.getStatus(), ex.getMessage());
    }

    /** Bean Validation failures on @Valid request bodies → 422. */
    @ExceptionHandler(MethodArgumentNotValidException.class)
    public ResponseEntity<Map<String, String>> handleValidation(MethodArgumentNotValidException ex) {
        String message = ex.getBindingResult().getFieldErrors().stream()
                .map(this::formatFieldError)
                .distinct()
                .collect(Collectors.joining("; "));
        if (message.isEmpty()) {
            message = "Request validation failed";
        }
        return detail(HttpStatus.UNPROCESSABLE_ENTITY, message);
    }

    /** Malformed / unparseable request body → 422. */
    @ExceptionHandler(HttpMessageNotReadableException.class)
    public ResponseEntity<Map<String, String>> handleUnreadable(HttpMessageNotReadableException ex) {
        return detail(HttpStatus.UNPROCESSABLE_ENTITY, "Malformed request body");
    }

    /** Anything uncaught → 500. Logged with stack trace for operators. */
    @ExceptionHandler(Exception.class)
    public ResponseEntity<Map<String, String>> handleGeneric(Exception ex) {
        log.error("Unhandled exception", ex);
        String detail = ex.getMessage() != null ? ex.getMessage() : ex.toString();
        return detail(HttpStatus.INTERNAL_SERVER_ERROR, detail);
    }

    private String formatFieldError(FieldError error) {
        String msg = error.getDefaultMessage();
        return msg != null ? msg : error.getField() + " is invalid";
    }

    private ResponseEntity<Map<String, String>> detail(HttpStatus status, String detail) {
        return ResponseEntity.status(status).body(Map.of("detail", detail));
    }
}
