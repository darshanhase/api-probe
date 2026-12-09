package com.apiprobe.service;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

import org.springframework.stereotype.Service;

import com.apiprobe.dto.AssertionDto;
import com.apiprobe.dto.AssertionResultDto;
import com.apiprobe.exception.AppException;
import com.apiprobe.exception.ErrorCode;
import com.apiprobe.model.AssertionType;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;

/**
 * Small assertion engine: verifies a received HTTP response against the
 * five supported assertion types.
 *
 * Two entry points:
 *   - validate(...)  -> called BEFORE the request is sent, so a broken
 *     assertion fails fast with a validation error and no request is made.
 *   - evaluate(...)  -> called AFTER a response arrived. One failing
 *     assertion never stops the others from running.
 *
 * The switch statement over AssertionType keeps the logic readable for a
 * beginner: every case is independent and easy to extend.
 */
@Service
public class AssertionService {

    private final ObjectMapper objectMapper;

    public AssertionService(ObjectMapper objectMapper) {
        this.objectMapper = objectMapper;
    }

    /**
     * Structural validation of the user's assertions.
     *
     * @throws AppException INVALID_ASSERTION with a message the user can act on
     */
    public void validate(List<AssertionDto> assertions) {
        if (assertions == null) {
            return;
        }
        for (AssertionDto assertion : assertions) {
            if (assertion.getType() == null) {
                throw new AppException(ErrorCode.INVALID_ASSERTION, "Every assertion needs a type.");
            }
            switch (assertion.getType()) {
                case STATUS_EQUALS -> requireNumber(assertion, "expected must be an HTTP status code such as 200");
                case RESPONSE_TIME_BELOW -> {
                    requireNumber(assertion, "expected must be a duration in milliseconds such as 500");
                    if (number(assertion).longValue() <= 0) {
                        throw new AppException(ErrorCode.INVALID_ASSERTION,
                                "Response time threshold must be greater than 0 ms.");
                    }
                }
                case BODY_CONTAINS -> requireText(assertion, "expected must be the text to search for");
                case HEADER_EXISTS -> requireText(assertion, "expected must be a response header name such as Content-Type");
                case JSON_FIELD_EQUALS -> {
                    if (assertion.getField() == null || assertion.getField().isBlank()) {
                        throw new AppException(ErrorCode.INVALID_ASSERTION,
                                "JSON field assertion needs a field name, e.g. data.user.name");
                    }
                    if (assertion.getExpected() == null) {
                        throw new AppException(ErrorCode.INVALID_ASSERTION,
                                "JSON field assertion needs an expected value.");
                    }
                }
            }
        }
    }

    /**
     * Evaluates all assertions against a received response.
     *
     * @param statusCode HTTP status of the response (may be null on failure)
     * @param timeMs     measured execution time in milliseconds
     * @param body       response body as text (may be null/empty)
     * @param headers    response headers (case-insensitive lookup is done here)
     */
    public List<AssertionResultDto> evaluate(List<AssertionDto> assertions, Integer statusCode,
                                              long timeMs, String body, Map<String, List<String>> headers) {
        List<AssertionResultDto> results = new ArrayList<>();
        if (assertions == null || assertions.isEmpty()) {
            return results;
        }
        validate(assertions); // defensive: never evaluate malformed assertions

        for (AssertionDto assertion : assertions) {
            // Every assertion is independent: a failure below must not skip the rest.
            results.add(evaluateOne(assertion, statusCode, timeMs, body, headers));
        }
        return results;
    }

    private AssertionResultDto evaluateOne(AssertionDto assertion, Integer statusCode,
                                           long timeMs, String body, Map<String, List<String>> headers) {
        return switch (assertion.getType()) {
            case STATUS_EQUALS -> {
                int expected = number(assertion).intValue();
                boolean passed = statusCode != null && statusCode == expected;
                yield result(assertion, expected, statusCode, null, passed,
                        "Status code equals " + expected);
            }

            case RESPONSE_TIME_BELOW -> {
                long threshold = number(assertion).longValue();
                boolean passed = timeMs < threshold;
                yield result(assertion, threshold, timeMs, null, passed,
                        "Response time below " + threshold + " ms");
            }

            case BODY_CONTAINS -> {
                String expected = String.valueOf(assertion.getExpected());
                boolean passed = body != null && body.contains(expected);
                yield result(assertion, expected, null, null, passed,
                        "Response contains '" + expected + "'");
            }

            case HEADER_EXISTS -> {
                String expected = String.valueOf(assertion.getExpected());
                String actual = findHeaderValue(headers, expected);
                boolean passed = actual != null;
                yield result(assertion, expected, actual, null, passed,
                        "Header " + expected + " exists");
            }

            case JSON_FIELD_EQUALS -> evaluateJsonField(assertion, body);
        };
    }

    /** JSON field assertions compare values according to their JSON type. */
    private AssertionResultDto evaluateJsonField(AssertionDto assertion, String body) {
        String field = assertion.getField();
        Object expected = assertion.getExpected();

        JsonNode root;
        try {
            root = objectMapper.readTree(body == null ? "" : body);
        } catch (Exception e) {
            return result(assertion, expected, null, field, false,
                    "Response body is not valid JSON, cannot read field " + field);
        }

        JsonNode node = root;
        for (String part : field.split("\\.")) {
            if (node == null || !node.isObject() || !node.has(part)) {
                return result(assertion, expected, null, field, false,
                        "Field " + field + " not found in response");
            }
            node = node.get(part);
        }

        boolean passed = valuesMatch(expected, node);
        Object actual = node.isMissingNode() || node.isNull() ? null : objectMapper.convertValue(node, Object.class);
        return result(assertion, expected, actual, field, passed,
                "Field " + field + " equals " + expected);
    }

    /**
     * Type-aware comparison:
     *   expected string   -> response node must be textual and equal,
     *   expected number   -> response node must be numeric with the same value,
     *   expected boolean  -> response node must be boolean and equal.
     * A type mismatch is a FAIL, not a silent string conversion.
     */
    private boolean valuesMatch(Object expected, JsonNode node) {
        if (expected instanceof String text) {
            return node.isTextual() && node.asText().equals(text);
        }
        if (expected instanceof Number number) {
            return node.isNumber()
                    && node.decimalValue().compareTo(new BigDecimal(number.toString())) == 0;
        }
        if (expected instanceof Boolean bool) {
            return node.isBoolean() && node.asBoolean() == bool;
        }
        return false;
    }

    // ---------------------------------------------------------------
    // helpers
    // ---------------------------------------------------------------

    private AssertionResultDto result(AssertionDto assertion, Object expected, Object actual,
                                      String field, boolean passed, String description) {
        String prefix = passed ? "PASS - " : "FAIL - ";
        return new AssertionResultDto(assertion.getType(), expected, actual, field, passed, prefix + description);
    }

    private String findHeaderValue(Map<String, List<String>> headers, String name) {
        if (headers == null || name == null) {
            return null;
        }
        for (Map.Entry<String, List<String>> entry : headers.entrySet()) {
            if (entry.getKey() != null && entry.getKey().equalsIgnoreCase(name)
                    && entry.getValue() != null && !entry.getValue().isEmpty()) {
                return entry.getValue().get(0);
            }
        }
        return null;
    }

    private Number number(AssertionDto assertion) {
        if (assertion.getExpected() instanceof Number number) {
            return number;
        }
        throw new AppException(ErrorCode.INVALID_ASSERTION,
                "Assertion " + assertion.getType() + " expects a numeric value.");
    }

    private void requireNumber(AssertionDto assertion, String hint) {
        if (!(assertion.getExpected() instanceof Number)) {
            throw new AppException(ErrorCode.INVALID_ASSERTION,
                    "Assertion " + assertion.getType() + ": " + hint + ".");
        }
    }

    private void requireText(AssertionDto assertion, String hint) {
        if (assertion.getExpected() == null || String.valueOf(assertion.getExpected()).isBlank()) {
            throw new AppException(ErrorCode.INVALID_ASSERTION,
                    "Assertion " + assertion.getType() + ": " + hint + ".");
        }
    }
}
