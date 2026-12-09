package com.apiprobe.util;

import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.regex.Pattern;

import com.apiprobe.dto.KeyValueDto;
import com.apiprobe.exception.AppException;
import com.apiprobe.exception.ErrorCode;

/**
 * Validates request header names and values before they are handed to
 * java.net.http.HttpClient (which would throw an IllegalArgumentException
 * with a less friendly message).
 *
 * Checks:
 *   1. Name must be a valid RFC 7230 token (letters, digits and !#$%&'*+-.^_`|~).
 *   2. Value must not contain CR or LF - otherwise a malicious value could
 *      inject an extra header (header injection / request splitting).
 *   3. Headers that HttpClient manages itself (Host, Content-Length, ...) are
 *      rejected with an explanation instead of a generic failure.
 */
public final class HeaderValidator {

    // RFC 7230 header field name token.
    private static final Pattern HEADER_NAME = Pattern.compile("^[!#$%&'*+\\-.^_`|~0-9A-Za-z]+$");

    /**
     * Headers java.net.http.HttpClient refuses to set (jdk.httpclient restricted headers).
     * Content-Length and Transfer-Encoding are computed from the body publisher.
     */
    private static final Set<String> RESTRICTED_HEADERS = Set.of(
            "connection", "content-length", "expect", "host", "transfer-encoding", "upgrade");

    private HeaderValidator() {
    }

    /** Validates one header row and returns it unchanged (fluent style). */
    public static KeyValueDto validate(KeyValueDto header) {
        String name = header.getKey();
        if (name == null || name.isBlank()) {
            throw new AppException(ErrorCode.INVALID_HEADER, "Header name must not be blank.");
        }
        name = name.trim();
        if (!HEADER_NAME.matcher(name).matches()) {
            throw new AppException(ErrorCode.INVALID_HEADER,
                    "Invalid header name '" + name + "'. Use letters, digits and standard header punctuation.");
        }
        String value = header.getValue() == null ? "" : header.getValue();
        if (value.indexOf('\r') >= 0 || value.indexOf('\n') >= 0) {
            throw new AppException(ErrorCode.INVALID_HEADER,
                    "Header '" + name + "' contains an illegal line break.");
        }
        if (RESTRICTED_HEADERS.contains(name.toLowerCase(Locale.ROOT))) {
            throw new AppException(ErrorCode.INVALID_HEADER,
                    "Header '" + name + "' is managed by the HTTP client and cannot be set manually.");
        }
        return header;
    }

    /** Validates every enabled header row (disabled rows are never sent). */
    public static void validateAll(List<KeyValueDto> headers) {
        if (headers == null) {
            return;
        }
        for (KeyValueDto header : headers) {
            if (header != null && header.isEnabled()) {
                validate(header);
            }
        }
    }

    /** True when an enabled header with this name already exists (case-insensitive). */
    public static boolean hasHeader(List<KeyValueDto> headers, String name) {
        if (headers == null) {
            return false;
        }
        return headers.stream()
                .filter(h -> h != null && h.isEnabled() && h.getKey() != null)
                .anyMatch(h -> h.getKey().trim().equalsIgnoreCase(name));
    }
}
