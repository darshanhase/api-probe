package com.apiprobe.util;

import org.springframework.http.HttpStatus;

/**
 * Returns the reason phrase for a status code ("200" -> "OK").
 *
 * java.net.http.HttpClient does not expose the reason phrase of a response,
 * so we derive it from Spring's HttpStatus enum. Unknown codes (e.g. 599)
 * fall back to a generic description instead of throwing.
 */
public final class HttpStatusText {

    private HttpStatusText() {
    }

    public static String of(Integer statusCode) {
        if (statusCode == null) {
            return null;
        }
        try {
            return HttpStatus.valueOf(statusCode).getReasonPhrase();
        } catch (IllegalArgumentException unknownCode) {
            return "Unknown";
        }
    }
}
