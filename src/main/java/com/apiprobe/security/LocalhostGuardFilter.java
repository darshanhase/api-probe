package com.apiprobe.security;

import java.io.IOException;
import java.net.URI;
import java.util.Locale;

import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;
import org.springframework.stereotype.Component;
import org.springframework.web.filter.OncePerRequestFilter;

import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;

/**
 * Rejects requests that do not look like they come from a local browser.
 *
 * Two checks (prompt.txt section 20):
 *
 *   1. Host header - the app is bound to 127.0.0.1. If a request arrives
 *      with a Host of "evil.example.com" (DNS rebinding: the attacker's
 *      domain resolves to 127.0.0.1), we refuse to answer.
 *
 *   2. Origin header - browsers attach Origin to cross-origin POST/PUT/
 *      DELETE requests. A non-local Origin means another web page is trying
 *      to drive API Probe; we refuse it instead of relying on CORS (we
 *      never send CORS headers, but rejecting early is clearer).
 *
 * Requests without an Origin header (curl, the benchmark script, plain
 * same-origin GETs) are allowed: this is a single-user local tool, and
 * every check that matters for browsers still applies.
 *
 * The filter runs before the DispatcherServlet, so it writes the same
 * {errorCode, message, timestamp} JSON contract as GlobalExceptionHandler.
 */
@Component
@Order(Ordered.HIGHEST_PRECEDENCE)
public class LocalhostGuardFilter extends OncePerRequestFilter {

    @Override
    protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response,
                                    FilterChain filterChain) throws ServletException, IOException {
        if (!isLocalHost(request.getHeader("Host"))) {
            reject(response, "FORBIDDEN", "Requests must target localhost or 127.0.0.1.");
            return;
        }
        if (!isLocalOrigin(request.getHeader("Origin"))) {
            reject(response, "FORBIDDEN", "Cross-origin requests from non-local pages are not allowed.");
            return;
        }
        filterChain.doFilter(request, response);
    }

    /**
     * True when the Host header names a loopback address (port optional).
     * A missing Host header is tolerated for HTTP/1.0-style test clients;
     * every real browser sends one.
     */
    private boolean isLocalHost(String hostHeader) {
        if (hostHeader == null || hostHeader.isBlank()) {
            return true;
        }
        String host = hostHeader.trim();
        if (host.startsWith("[")) {
            // IPv6 literal: [::1]:8080 -> ::1
            int closingBracket = host.indexOf(']');
            host = closingBracket > 0 ? host.substring(1, closingBracket) : host;
        } else {
            int colon = host.indexOf(':');
            if (colon >= 0) {
                host = host.substring(0, colon); // strip the port
            }
        }
        return isLoopback(host);
    }

    /**
     * True when the Origin header is http(s) on a loopback host.
     * No Origin header at all is allowed (curl, benchmark script, GETs).
     * Any other value - including "null" from sandboxed pages - is refused.
     */
    private boolean isLocalOrigin(String origin) {
        if (origin == null || origin.isBlank()) {
            return true;
        }
        try {
            URI uri = URI.create(origin.trim());
            String scheme = uri.getScheme() == null ? "" : uri.getScheme().toLowerCase(Locale.ROOT);
            if (!scheme.equals("http") && !scheme.equals("https")) {
                return false;
            }
            return uri.getHost() != null && isLoopback(uri.getHost());
        } catch (IllegalArgumentException malformed) {
            return false;
        }
    }

    private boolean isLoopback(String host) {
        return host.equalsIgnoreCase("localhost")
                || host.equals("127.0.0.1")
                || host.equals("::1")
                || host.startsWith("127."); // the whole 127.0.0.0/8 range
    }

    /** Writes the standard API Probe error contract with status 403. */
    private void reject(HttpServletResponse response, String code, String message) throws IOException {
        response.setStatus(HttpServletResponse.SC_FORBIDDEN);
        response.setContentType("application/json");
        response.setCharacterEncoding("UTF-8");
        String body = "{\"errorCode\":\"" + code + "\",\"message\":\"" + message
                + "\",\"timestamp\":\"" + java.time.Instant.now() + "\"}";
        response.getWriter().write(body);
    }
}
