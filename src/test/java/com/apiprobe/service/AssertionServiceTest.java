package com.apiprobe.service;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.Test;

import com.apiprobe.dto.AssertionDto;
import com.apiprobe.dto.AssertionResultDto;
import com.apiprobe.exception.AppException;
import com.apiprobe.exception.ErrorCode;
import com.apiprobe.model.AssertionType;
import com.fasterxml.jackson.databind.ObjectMapper;

/**
 * Unit tests for the assertion engine (all five assertion types).
 *
 * No Spring context: AssertionService only needs an ObjectMapper, so the
 * service is created directly with `new`.
 */
class AssertionServiceTest {

    private final AssertionService service = new AssertionService(new ObjectMapper());

    private static final String JSON_BODY =
            "{\"name\":\"api-probe\",\"count\":42,\"ok\":true}";

    private static final Map<String, List<String>> HEADERS =
            Map.of("Content-Type", List.of("application/json"));

    private static AssertionDto assertion(AssertionType type, Object expected) {
        return new AssertionDto(type, expected, null);
    }

    /** A response every assertion in this test suite agrees with. */
    private List<AssertionResultDto> evaluateAllGood() {
        return service.evaluate(List.of(
                assertion(AssertionType.STATUS_EQUALS, 200),
                assertion(AssertionType.RESPONSE_TIME_BELOW, 5000),
                assertion(AssertionType.BODY_CONTAINS, "api-probe"),
                assertion(AssertionType.HEADER_EXISTS, "Content-Type"),
                new AssertionDto(AssertionType.JSON_FIELD_EQUALS, "api-probe", "name")),
                200, 42, JSON_BODY, HEADERS);
    }

    @Test
    void allFiveAssertionTypesPassOnAMatchingResponse() {
        List<AssertionResultDto> results = evaluateAllGood();
        assertEquals(5, results.size());
        for (AssertionResultDto result : results) {
            assertTrue(result.isPassed(), "Expected PASS for " + result.getMessage());
            assertTrue(result.getMessage().startsWith("PASS - "));
        }
    }

    @Test
    void jsonFieldTypeMismatchIsAFailureNotAStringConversion() {
        // Response has the number 42, the assertion expects the string "42".
        List<AssertionResultDto> results = service.evaluate(
                List.of(new AssertionDto(AssertionType.JSON_FIELD_EQUALS, "42", "count")),
                200, 10, JSON_BODY, HEADERS);
        assertFalse(results.get(0).isPassed());
        assertTrue(results.get(0).getMessage().contains("count"));
    }

    @Test
    void malformedAssertionIsRejectedBeforeAnyRequestIsSent() {
        // STATUS_EQUALS with a text expected value can never pass - fail fast.
        AppException error = assertThrows(AppException.class,
                () -> service.validate(List.of(assertion(AssertionType.STATUS_EQUALS, "200"))));
        assertEquals(ErrorCode.INVALID_ASSERTION, error.getErrorCode());

        // A JSON field assertion without a field name is also invalid.
        AppException missingField = assertThrows(AppException.class,
                () -> service.validate(List.of(
                        new AssertionDto(AssertionType.JSON_FIELD_EQUALS, "x", null))));
        assertEquals(ErrorCode.INVALID_ASSERTION, missingField.getErrorCode());
    }

    @Test
    void oneFailingAssertionNeverStopsTheOthers() {
        List<AssertionResultDto> results = service.evaluate(List.of(
                assertion(AssertionType.STATUS_EQUALS, 999),   // fails: actual is 200
                assertion(AssertionType.BODY_CONTAINS, "api-probe"), // passes
                assertion(AssertionType.HEADER_EXISTS, "Content-Type")), // passes
                200, 42, JSON_BODY, HEADERS);

        assertEquals(3, results.size());
        assertFalse(results.get(0).isPassed());
        assertTrue(results.get(1).isPassed());
        assertTrue(results.get(2).isPassed());
    }
}
