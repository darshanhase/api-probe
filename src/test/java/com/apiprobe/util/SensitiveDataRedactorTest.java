package com.apiprobe.util;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.Test;

import com.apiprobe.dto.KeyValueDto;

/** Unit tests for sensitive data redaction before persistence. */
class SensitiveDataRedactorTest {

    @Test
    void sensitiveHeaderValuesAreReplaced() {
        List<KeyValueDto> headers = List.of(
                new KeyValueDto("Authorization", "Bearer secret-token", true),
                new KeyValueDto("Accept", "application/json", true),
                new KeyValueDto("Cookie", "session=abc", true));

        List<KeyValueDto> redacted = SensitiveDataRedactor.redactHeaderRows(headers);

        assertEquals("[REDACTED]", redacted.get(0).getValue());
        assertEquals("application/json", redacted.get(1).getValue());
        assertEquals("[REDACTED]", redacted.get(2).getValue());
        // original objects are untouched
        assertEquals("Bearer secret-token", headers.get(0).getValue());
    }

    @Test
    void knownSecretValuesAreReplacedInsideText() {
        String body = "{\"token\":\"abcd1234\",\"note\":\"use abcd1234 carefully\"}";
        String result = SensitiveDataRedactor.redactSecrets(body, List.of("abcd1234"));
        assertFalse(result.contains("abcd1234"));
        assertTrue(result.contains("[REDACTED]"));
    }

    @Test
    void veryShortSecretsAreNotReplacedGlobally() {
        // A 2-character "secret" would corrupt normal text; we skip it on purpose.
        String text = "ab";
        assertEquals(text, SensitiveDataRedactor.redactSecrets(text, List.of("ab")));
    }

    @Test
    void responseCookieHeaderIsRedacted() {
        Map<String, List<String>> headers = Map.of(
                "Set-Cookie", List.of("session=xyz"),
                "Content-Type", List.of("application/json"));
        Map<String, List<String>> result = SensitiveDataRedactor.redactResponseHeaders(headers);
        assertEquals(List.of("[REDACTED]"), result.get("Set-Cookie"));
        assertEquals(List.of("application/json"), result.get("Content-Type"));
    }
}
