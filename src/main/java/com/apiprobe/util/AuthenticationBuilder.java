package com.apiprobe.util;

import java.nio.charset.StandardCharsets;
import java.util.Base64;
import java.util.List;

import com.apiprobe.dto.AuthConfigDto;
import com.apiprobe.exception.AppException;
import com.apiprobe.exception.ErrorCode;
import com.apiprobe.model.ApiKeyLocation;
import com.apiprobe.model.AuthType;

/**
 * Turns the user's authentication configuration into concrete header or
 * query-parameter values for the outgoing request.
 *
 * This class is stateless and has no Spring annotations on purpose: it is a
 * pure function of its input, which makes it trivial to unit test.
 *
 * SECURITY: the produced values (Bearer token, Basic credential, API key)
 * are secret. They are used only while the request executes and must never
 * be written to the database or logs.
 */
public final class AuthenticationBuilder {

    /** Result of applying an authentication configuration. */
    public record AuthValues(String headerName, String headerValue, String queryName, String queryValue) {

        public boolean hasHeader() {
            return headerName != null;
        }

        public boolean hasQuery() {
            return queryName != null;
        }
    }

    private AuthenticationBuilder() {
    }

    /**
     * Validates the auth configuration and builds the header/query values.
     *
     * @throws AppException VALIDATION_ERROR when a required field is missing
     */
    public static AuthValues build(AuthConfigDto auth) {
        if (auth == null || auth.getType() == null || auth.getType() == AuthType.NONE) {
            return new AuthValues(null, null, null, null);
        }
        return switch (auth.getType()) {
            case NONE -> new AuthValues(null, null, null, null);

            case BEARER -> {
                String token = require(auth.getToken(), "Bearer token");
                yield new AuthValues("Authorization", "Bearer " + token, null, null);
            }

            case BASIC -> {
                String username = require(auth.getUsername(), "Basic authentication username");
                String password = require(auth.getPassword(), "Basic authentication password");
                // Base64 is an ENCODING, not encryption - see docs/learning-guide.md.
                String credentials = username + ":" + password;
                String encoded = Base64.getEncoder().encodeToString(credentials.getBytes(StandardCharsets.UTF_8));
                yield new AuthValues("Authorization", "Basic " + encoded, null, null);
            }

            case API_KEY -> {
                String keyName = require(auth.getKeyName(), "API key name");
                String keyValue = require(auth.getKeyValue(), "API key value");
                ApiKeyLocation location = auth.getKeyLocation() == null ? ApiKeyLocation.HEADER : auth.getKeyLocation();
                if (location == ApiKeyLocation.HEADER) {
                    yield new AuthValues(keyName, keyValue, null, null);
                }
                yield new AuthValues(null, null, keyName, keyValue);
            }
        };
    }

    /**
     * Every secret string produced by this configuration. The execution
     * service uses these values to redact them from anything that gets
     * persisted (URL, headers, bodies).
     */
    public static List<String> secretValues(AuthConfigDto auth) {
        if (auth == null || auth.getType() == null || auth.getType() == AuthType.NONE) {
            return List.of();
        }
        return switch (auth.getType()) {
            case BEARER -> nonEmpty(auth.getToken());
            case BASIC -> nonEmpty(auth.getPassword());
            case API_KEY -> nonEmpty(auth.getKeyValue());
            case NONE -> List.of();
        };
    }

    private static List<String> nonEmpty(String value) {
        return value == null || value.isBlank() ? List.of() : List.of(value);
    }

    private static String require(String value, String fieldName) {
        if (value == null || value.isBlank()) {
            throw new AppException(ErrorCode.VALIDATION_ERROR, fieldName + " is required for the selected authentication type.");
        }
        return value;
    }
}
