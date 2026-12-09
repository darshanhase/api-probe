package com.apiprobe.model;

/**
 * The four request body types supported by API Probe.
 * Multipart/file uploads are deliberately out of scope.
 */
public enum BodyType {
    /** No body at all (typical for GET/DELETE). */
    NONE,
    /** Raw JSON, validated with Jackson before sending. */
    JSON,
    /** Plain text sent unchanged. */
    TEXT,
    /** application/x-www-form-urlencoded key/value pairs. */
    FORM
}
