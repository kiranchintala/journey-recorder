package com.chase.recorder.exception;

import lombok.Getter;
import org.springframework.http.HttpStatus;

/**
 * Carries an HTTP status and a detail message that {@link GlobalExceptionHandler}
 * renders as a {@code {"detail": "..."}} response body.
 */
@Getter
public class ApiException extends RuntimeException {

    private final HttpStatus status;

    public ApiException(HttpStatus status, String detail) {
        super(detail);
        this.status = status;
    }
}
