package com.apiprobe.util;

import java.io.UnsupportedEncodingException;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.util.List;

import com.apiprobe.dto.KeyValueDto;
import com.apiprobe.exception.AppException;
import com.apiprobe.exception.ErrorCode;

/**
 * Builds the final target URL from the base URL typed by the user plus the
 * enabled query parameter rows.
 *
 * Rules:
 *   - Parameters already present in the base URL are preserved.
 *   - Repeated parameter names are allowed (?tag=a&tag=b).
 *   - Disabled rows are skipped.
 *   - Keys and values are percent-encoded with URLEncoder (UTF-8), which is
 *     the standard encoding for query strings: space becomes '+'.
 *   - A '#fragment' stays at the very end of the URL.
 *
 * We deliberately do NOT write a full URL parser - java.net.URI and
 * URLEncoder cover everything we need.
 */
public final class UrlBuilder {

    private UrlBuilder() {
    }

    /** Appends enabled query parameters to the base URL. */
    public static String appendQueryParams(String baseUrl, List<KeyValueDto> params) {
        if (params == null || params.isEmpty()) {
            return baseUrl;
        }

        // Split off the fragment so it can be re-attached at the end.
        String fragment = "";
        String base = baseUrl;
        int fragmentIndex = base.indexOf('#');
        if (fragmentIndex >= 0) {
            fragment = base.substring(fragmentIndex);
            base = base.substring(0, fragmentIndex);
        }

        StringBuilder result = new StringBuilder(base);
        boolean anyAdded = false;

        for (KeyValueDto param : params) {
            if (param == null || !param.isEnabled() || param.getKey() == null || param.getKey().isBlank()) {
                continue; // disabled or empty rows are ignored
            }
            // Insert '?' (no query yet) or '&' (query already present) only when
            // the builder does not already end with a separator.
            if (!result.isEmpty() && !endsWithSeparator(result)) {
                result.append(result.indexOf("?") >= 0 ? '&' : '?');
            }
            result.append(encode(param.getKey()))
                    .append('=')
                    .append(encode(param.getValue() == null ? "" : param.getValue()));
            anyAdded = true;
        }

        if (!anyAdded) {
            return baseUrl; // nothing enabled: leave the URL untouched
        }
        return result.append(fragment).toString();
    }

    private static boolean endsWithSeparator(StringBuilder value) {
        if (value.isEmpty()) {
            return false;
        }
        char last = value.charAt(value.length() - 1);
        return last == '?' || last == '&';
    }

    /** Percent-encodes a query parameter name or value. */
    public static String encode(String value) {
        try {
            return URLEncoder.encode(value, StandardCharsets.UTF_8.name());
        } catch (UnsupportedEncodingException e) {
            // UTF-8 is guaranteed on every JVM - this can never happen.
            throw new AppException(ErrorCode.INVALID_URL, "Could not encode query parameter.", e);
        }
    }
}
