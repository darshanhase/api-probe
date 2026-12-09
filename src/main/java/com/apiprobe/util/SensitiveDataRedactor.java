package com.apiprobe.util;

import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.Locale;
import java.util.Map;

import com.apiprobe.dto.KeyValueDto;

/**
 * Removes known secret material from anything that is about to be persisted
 * in SQLite or returned to the browser.
 *
 * HONEST LIMITATION (also stated in the UI and the docs): redaction is
 * best-effort. We always redact well-known sensitive header names and the
 * exact secret values we know about (tokens, passwords, API keys, secret
 * environment variables). We cannot guess every secret a target API might
 * return or a user might type into a URL - that is why payload storage is
 * opt-in and a warning is shown.
 */
public final class SensitiveDataRedactor {

    public static final String REDACTED = "[REDACTED]";

    /** Header names that are always redacted before persistence (case-insensitive). */
    private static final List<String> SENSITIVE_HEADERS = List.of(
            "authorization", "proxy-authorization", "cookie", "set-cookie",
            "x-api-key", "api-key", "x-auth-token", "x-access-token", "x-csrf-token");

    /** Secrets shorter than this are not replaced globally (too likely to collide with normal text). */
    private static final int MIN_SECRET_LENGTH = 4;

    private SensitiveDataRedactor() {
    }

    /** Redacts sensitive header rows (a copy is returned; inputs are untouched). */
    public static List<KeyValueDto> redactHeaderRows(List<KeyValueDto> headers) {
        List<KeyValueDto> result = new ArrayList<>();
        if (headers == null) {
            return result;
        }
        for (KeyValueDto header : headers) {
            if (header == null) {
                continue;
            }
            boolean sensitive = header.getKey() != null
                    && SENSITIVE_HEADERS.contains(header.getKey().trim().toLowerCase(Locale.ROOT));
            result.add(new KeyValueDto(header.getKey(),
                    sensitive ? REDACTED : header.getValue(),
                    header.isEnabled()));
        }
        return result;
    }

    /** Redacts values inside a response header map (e.g. Set-Cookie). */
    public static Map<String, List<String>> redactResponseHeaders(Map<String, List<String>> headers) {
        if (headers == null) {
            return Map.of();
        }
        return headers.entrySet().stream().collect(
                java.util.stream.Collectors.toMap(
                        Map.Entry::getKey,
                        entry -> SENSITIVE_HEADERS.contains(entry.getKey().toLowerCase(Locale.ROOT))
                                ? List.of(REDACTED)
                                : entry.getValue()));
    }

    /**
     * Replaces every occurrence of the given secret values inside a text
     * (URL, request body or response body about to be stored).
     */
    public static String redactSecrets(String text, Collection<String> secrets) {
        if (text == null || secrets == null || secrets.isEmpty()) {
            return text;
        }
        String result = text;
        for (String secret : secrets) {
            if (secret != null && secret.length() >= MIN_SECRET_LENGTH) {
                result = result.replace(secret, REDACTED);
            }
        }
        return result;
    }
}
