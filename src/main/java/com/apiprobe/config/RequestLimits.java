package com.apiprobe.config;

import org.springframework.boot.context.properties.ConfigurationProperties;

/**
 * Typed view over the custom "app.request.*" properties in application.properties.
 *
 * Why a class instead of many @Value fields?
 *   - One place documents every tunable limit.
 *   - Spring binds properties for us (relaxed binding: max-response-bytes
 *     becomes maxResponseBytes automatically).
 *   - The bean can be injected anywhere with constructor injection.
 *
 * The class is immutable: all fields are final and set through the constructor.
 */
@ConfigurationProperties(prefix = "app.request")
public record RequestLimits(
        int timeoutMs,             // default timeout for outgoing requests
        int maxTimeoutMs,          // hard upper bound for a requested timeout
        long maxResponseBytes,     // maximum response body we will read
        long maxRequestBodyBytes,  // maximum size of a request body typed by the user
        int maxPageSize            // maximum page size for history listing
) {

    /**
     * Clamps a caller supplied timeout into the allowed range:
     * anything missing/invalid -> default, anything above the maximum -> maximum.
     */
    public int clampTimeout(Integer requested) {
        if (requested == null || requested <= 0) {
            return timeoutMs;
        }
        return Math.min(requested, maxTimeoutMs);
    }
}
