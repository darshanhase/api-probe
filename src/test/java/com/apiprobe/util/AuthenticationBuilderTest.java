package com.apiprobe.util;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.nio.charset.StandardCharsets;
import java.util.Base64;
import java.util.List;

import org.junit.jupiter.api.Test;

import com.apiprobe.dto.AuthConfigDto;
import com.apiprobe.exception.AppException;
import com.apiprobe.exception.ErrorCode;
import com.apiprobe.model.ApiKeyLocation;
import com.apiprobe.model.AuthType;
import com.apiprobe.util.AuthenticationBuilder.AuthValues;

/** Unit tests for authentication header/query construction. */
class AuthenticationBuilderTest {

    @Test
    void noAuthProducesNoValues() {
        AuthValues values = AuthenticationBuilder.build(new AuthConfigDto());
        assertEquals(false, values.hasHeader());
        assertEquals(false, values.hasQuery());
    }

    @Test
    void bearerProducesAuthorizationHeader() {
        AuthConfigDto auth = new AuthConfigDto();
        auth.setType(AuthType.BEARER);
        auth.setToken("my-token");
        AuthValues values = AuthenticationBuilder.build(auth);
        assertEquals("Authorization", values.headerName());
        assertEquals("Bearer my-token", values.headerValue());
    }

    @Test
    void basicProducesBase64EncodedCredentials() {
        AuthConfigDto auth = new AuthConfigDto();
        auth.setType(AuthType.BASIC);
        auth.setUsername("admin");
        auth.setPassword("p@ss");
        AuthValues values = AuthenticationBuilder.build(auth);
        String expected = Base64.getEncoder()
                .encodeToString("admin:p@ss".getBytes(StandardCharsets.UTF_8));
        assertEquals("Authorization", values.headerName());
        assertEquals("Basic " + expected, values.headerValue());
    }

    @Test
    void apiKeyCanBePlacedInHeaderOrQuery() {
        AuthConfigDto headerAuth = new AuthConfigDto();
        headerAuth.setType(AuthType.API_KEY);
        headerAuth.setKeyName("X-API-Key");
        headerAuth.setKeyValue("abc");
        headerAuth.setKeyLocation(ApiKeyLocation.HEADER);
        AuthValues asHeader = AuthenticationBuilder.build(headerAuth);
        assertEquals("X-API-Key", asHeader.headerName());
        assertEquals("abc", asHeader.headerValue());

        headerAuth.setKeyLocation(ApiKeyLocation.QUERY);
        AuthValues asQuery = AuthenticationBuilder.build(headerAuth);
        assertEquals("X-API-Key", asQuery.queryName());
        assertEquals("abc", asQuery.queryValue());
    }

    @Test
    void missingRequiredFieldFailsWithValidationErrorCode() {
        AuthConfigDto auth = new AuthConfigDto();
        auth.setType(AuthType.BEARER); // token missing
        AppException error = assertThrows(AppException.class, () -> AuthenticationBuilder.build(auth));
        assertEquals(ErrorCode.VALIDATION_ERROR, error.getErrorCode());
        assertTrue(error.getMessage().contains("Bearer token"));
    }

    @Test
    void secretValuesAreCollectedForRedaction() {
        AuthConfigDto auth = new AuthConfigDto();
        auth.setType(AuthType.BASIC);
        auth.setUsername("admin");
        auth.setPassword("supersecret");
        List<String> secrets = AuthenticationBuilder.secretValues(auth);
        assertEquals(List.of("supersecret"), secrets);
        assertEquals(List.of(), AuthenticationBuilder.secretValues(new AuthConfigDto()));
    }
}
