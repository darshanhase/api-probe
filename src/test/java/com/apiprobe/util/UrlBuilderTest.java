package com.apiprobe.util;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

import java.util.List;

import org.junit.jupiter.api.Test;

import com.apiprobe.dto.KeyValueDto;
import com.apiprobe.exception.AppException;
import com.apiprobe.exception.ErrorCode;

/**
 * Unit tests for query string construction.
 * No Spring context is needed: UrlBuilder is a pure static utility.
 */
class UrlBuilderTest {

    private static KeyValueDto param(String key, String value, boolean enabled) {
        return new KeyValueDto(key, value, enabled);
    }

    @Test
    void appendsParametersWhenUrlHasNoQuery() {
        String result = UrlBuilder.appendQueryParams("https://example.com/users",
                List.of(param("page", "1", true), param("limit", "10", true)));
        assertEquals("https://example.com/users?page=1&limit=10", result);
    }

    @Test
    void keepsExistingQueryAndUsesAmpersand() {
        String result = UrlBuilder.appendQueryParams("https://example.com/users?active=true",
                List.of(param("page", "2", true)));
        assertEquals("https://example.com/users?active=true&page=2", result);
    }

    @Test
    void skipsDisabledParameters() {
        String result = UrlBuilder.appendQueryParams("https://example.com/users",
                List.of(param("page", "1", true), param("secret", "x", false)));
        assertEquals("https://example.com/users?page=1", result);
    }

    @Test
    void percentEncodesKeysAndValues() {
        String result = UrlBuilder.appendQueryParams("https://example.com/search",
                List.of(param("q", "java & spring", true)));
        assertEquals("https://example.com/search?q=java+%26+spring", result);
    }

    @Test
    void supportsRepeatedNamesAndKeepsFragmentLast() {
        String result = UrlBuilder.appendQueryParams("https://example.com/tags#list",
                List.of(param("tag", "a", true), param("tag", "b", true)));
        assertEquals("https://example.com/tags?tag=a&tag=b#list", result);
    }

    @Test
    void returnsOriginalUrlWhenNoParameterIsEnabled() {
        String original = "https://example.com/users?x=1";
        assertEquals(original, UrlBuilder.appendQueryParams(original,
                List.of(param("y", "2", false))));
    }

    @Test
    void blankKeyIsIgnored() {
        String original = "https://example.com/users";
        assertEquals(original, UrlBuilder.appendQueryParams(original, List.of(param("  ", "v", true))));
    }

    @Test
    void encodeNeverThrowsForNormalText() {
        assertEquals("a%2Bb", UrlBuilder.encode("a+b"));
        AppException error = assertThrows(AppException.class, () -> {
            throw new AppException(ErrorCode.INVALID_URL, "test");
        });
        assertEquals(ErrorCode.INVALID_URL, error.getErrorCode());
    }
}
