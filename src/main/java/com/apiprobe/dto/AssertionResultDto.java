package com.apiprobe.dto;

import com.apiprobe.model.AssertionType;

/**
 * Outcome of a single assertion, returned to the frontend and stored in
 * request_history.assertion_results as JSON.
 */
public class AssertionResultDto {

    private AssertionType type;

    /** What the user asked for (echoed back for display). */
    private Object expected;

    /** What the response actually contained (number, string or boolean). */
    private Object actual;

    /** For JSON_FIELD_EQUALS: which field was inspected. */
    private String field;

    private boolean passed;

    /** Human readable line, e.g. "PASS - Status code equals 200". */
    private String message;

    public AssertionResultDto() {
    }

    public AssertionResultDto(AssertionType type, Object expected, Object actual,
                              String field, boolean passed, String message) {
        this.type = type;
        this.expected = expected;
        this.actual = actual;
        this.field = field;
        this.passed = passed;
        this.message = message;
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

    public Object getActual() {
        return actual;
    }

    public void setActual(Object actual) {
        this.actual = actual;
    }

    public String getField() {
        return field;
    }

    public void setField(String field) {
        this.field = field;
    }

    public boolean isPassed() {
        return passed;
    }

    public void setPassed(boolean passed) {
        this.passed = passed;
    }

    public String getMessage() {
        return message;
    }

    public void setMessage(String message) {
        this.message = message;
    }
}
