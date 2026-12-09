package com.apiprobe.dto;

import com.apiprobe.model.AssertionType;

import jakarta.validation.constraints.NotNull;

/**
 * One assertion configured by the user in the "Tests" tab.
 *
 *   { "type": "STATUS_EQUALS", "expected": 200 }
 *   { "type": "JSON_FIELD_EQUALS", "field": "data.user.name", "expected": "Darshan" }
 *
 * `expected` stays typed as Object because Jackson gives us Integer, Long,
 * Double, String or Boolean depending on the JSON the client sent. The
 * assertion engine compares values according to their JSON type.
 */
public class AssertionDto {

    @NotNull(message = "Assertion type is required")
    private AssertionType type;

    /** Expected value: number, string or boolean (meaning depends on type). */
    private Object expected;

    /** Only used by JSON_FIELD_EQUALS: simple name or "a.b.c" object path. */
    private String field;

    public AssertionDto() {
    }

    public AssertionDto(AssertionType type, Object expected, String field) {
        this.type = type;
        this.expected = expected;
        this.field = field;
    }

    public AssertionType getType() {
        return type;
    }

    public void setType(AssertionType type) {
        this.type = type;
    }

    public Object getExpected() {
        return expected;
    }

    public void setExpected(Object expected) {
        this.expected = expected;
    }

    public String getField() {
        return field;
    }

    public void setField(String field) {
        this.field = field;
    }
}
