package com.apiprobe.exception;

/**
 * The single application exception used across all layers.
 *
 * Carries:
 *   - an ErrorCode  -> the frontend can react programmatically,
 *   - a safe message -> shown to the user (never a stack trace).
 *
 * Throw it from services/utilities; GlobalExceptionHandler turns it into
 * a JSON error response with an appropriate HTTP status.
 */
public class AppException extends RuntimeException {

    private final ErrorCode errorCode;

    public AppException(ErrorCode errorCode, String message) {
        super(message);
        this.errorCode = errorCode;
    }

    public AppException(ErrorCode errorCode, String message, Throwable cause) {
        super(message, cause);
        this.errorCode = errorCode;
    }

    public ErrorCode getErrorCode() {
        return errorCode;
    }
}
