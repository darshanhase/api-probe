package com.apiprobe.util;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.Map;

import org.junit.jupiter.api.Test;

import com.apiprobe.exception.AppException;
import com.apiprobe.exception.ErrorCode;

/** Unit tests for {{variable}} substitution. */
class VariableResolverTest {

    @Test
    void substitutesAllPlaceholders() {
        String result = VariableResolver.resolve(
                "{{base_url}}/api/{{api_version}}/users",
                Map.of("base_url", "http://localhost:8080", "api_version", "v1"));
        assertEquals("http://localhost:8080/api/v1/users", result);
    }

    @Test
    void missingVariableThrowsClearError() {
        AppException error = assertThrows(AppException.class,
                () -> VariableResolver.resolve("{{missing}}/users", Map.of("other", "x")));
        assertEquals(ErrorCode.MISSING_VARIABLE, error.getErrorCode());
        assertTrue(error.getMessage().contains("missing"));
    }

    @Test
    void secretVariableWithoutValueThrowsSpecificError() {
        // EnvironmentService puts secret keys in the map with a null value.
        Map<String, String> variables = new java.util.HashMap<>();
        variables.put("api_token", null);
        AppException error = assertThrows(AppException.class,
                () -> VariableResolver.resolve("Bearer {{api_token}}", variables));
        assertEquals(ErrorCode.MISSING_VARIABLE, error.getErrorCode());
        assertTrue(error.getMessage().contains("secret"));
    }

    @Test
    void textWithoutPlaceholdersIsReturnedUnchanged() {
        assertEquals("https://example.com/users",
                VariableResolver.resolve("https://example.com/users", Map.of("a", "b")));
        assertEquals(null, VariableResolver.resolve(null, Map.of("a", "b")));
    }
}
