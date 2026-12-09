package com.apiprobe.dto;

import java.time.Instant;

/**
 * Standard error body produced by GlobalExceptionHandler.
 *
 * Example:
 * {
 *   "errorCode": "INVALID_URL",
 *   "message": "Please provide a valid HTTP or HTTPS URL.",
 *   "timestamp": "2026-01-01T10:00:00Z"
 * }
 */
public class ApiErrorDto {

    private String errorCode;
    private String message;
    private String timestamp;

    public ApiErrorDto() {
    }

    public ApiErrorDto(String errorCode, String message) {
        this.errorCode = errorCode;
        this.message = message;
        this.timestamp = Instant.now().toString();
    }

    public String getErrorCode() {
        return errorCode;
    }

    public void setErrorCode(String errorCode) {
        this.errorCode = errorCode;
    }

    public String getMessage() {
        return message;
    }

    public void setMessage(String message) {
        this.message = message;
    }

    public String getTimestamp() {
        return timestamp;
    }

    public void setTimestamp(String timestamp) {
        this.timestamp = timestamp;
    }
}
