package com.apiprobe.exception;

/**
 * Machine-readable error codes returned to the frontend in ApiErrorDto.
 *
 * We keep ONE exception class plus a small enum instead of dozens of
 * exception subclasses: the code distinguishes the case, the message
 * explains it to the user.
 */
public enum ErrorCode {
    // --- request validation ---
    INVALID_URL,
    INVALID_HTTP_METHOD,
    INVALID_HEADER,
    INVALID_JSON,
    INVALID_BODY,
    VALIDATION_ERROR,
    MISSING_VARIABLE,
    INVALID_ASSERTION,
    AUTH_CONFLICT,

    // --- execution (used when an error escapes the normal failure path) ---
    REQUEST_TIMEOUT,
    CONNECTION_FAILED,
    RESPONSE_TOO_LARGE,

    // --- persistence / lookup ---
    NOT_FOUND,
    METHOD_NOT_ALLOWED,
    DATABASE_ERROR,

    // --- fallback ---
    INTERNAL_ERROR
}
