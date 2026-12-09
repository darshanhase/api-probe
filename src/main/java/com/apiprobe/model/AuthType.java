package com.apiprobe.model;

/**
 * Authentication applied to the OUTGOING request (this is not login for
 * API Probe itself - API Probe has no user accounts).
 */
public enum AuthType {
    /** Send no authentication header. */
    NONE,
    /** Authorization: Bearer <token> */
    BEARER,
    /** Authorization: Basic <base64(username:password)> */
    BASIC,
    /** Custom key sent either as a header or as a query parameter. */
    API_KEY
}
