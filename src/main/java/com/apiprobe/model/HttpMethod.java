package com.apiprobe.model;

/**
 * The seven HTTP methods API Probe can send.
 *
 * Using an enum (instead of accepting any String) gives us:
 *   - a fixed set of valid values,
 *   - free validation through valueOf(),
 *   - readable code: method.name() produces the wire format ("GET", "POST").
 */
public enum HttpMethod {
    GET, POST, PUT, PATCH, DELETE, HEAD, OPTIONS
}
