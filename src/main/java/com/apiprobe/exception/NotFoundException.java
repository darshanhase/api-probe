package com.apiprobe.exception;

/**
 * Thrown when a requested record (history entry, collection, saved request
 * or environment) does not exist. Mapped to HTTP 404 by the global handler.
 */
public class NotFoundException extends AppException {

    public NotFoundException(String message) {
        super(ErrorCode.NOT_FOUND, message);
    }
}
