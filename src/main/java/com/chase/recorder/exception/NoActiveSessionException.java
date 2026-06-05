package com.chase.recorder.exception;

/**
 * Raised when an operation requires an active recording session but none exists.
 * <p>
 * This is a domain exception with no HTTP coupling; {@link GlobalExceptionHandler}
 * maps it to a 409.
 */
public class NoActiveSessionException extends RuntimeException {

    public NoActiveSessionException() {
        super("No active recording session. POST /api/v1/session/start first.");
    }
}
