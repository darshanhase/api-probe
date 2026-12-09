package com.apiprobe.model;

/**
 * The five supported assertion (test) types.
 * Evaluation logic lives in AssertionService and switches on this enum.
 */
public enum AssertionType {
    /** Response status code equals the expected number, e.g. 200. */
    STATUS_EQUALS,
    /** Whole request (headers + body) completed within N milliseconds. */
    RESPONSE_TIME_BELOW,
    /** Raw response body contains the expected text. */
    BODY_CONTAINS,
    /** Response has a header with the expected name. */
    HEADER_EXISTS,
    /** A JSON field (simple or dot-separated path) equals the expected value. */
    JSON_FIELD_EQUALS
}
