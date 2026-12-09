package com.apiprobe.dto;

import jakarta.validation.constraints.NotBlank;

/**
 * One key/value row shared by headers, query parameters and form fields.
 *
 * This is a plain Java class (not a record) on purpose:
 *   - `enabled = true` gives every row a default value out of the box,
 *   - Jackson fills the fields through the setters after construction.
 */
public class KeyValueDto {

    @NotBlank(message = "Key must not be blank")
    private String key;

    private String value = "";

    /** Disabled rows are ignored when the request is built. */
    private boolean enabled = true;

    public KeyValueDto() {
    }

    public KeyValueDto(String key, String value, boolean enabled) {
        this.key = key;
        this.value = value;
        this.enabled = enabled;
    }

    public String getKey() {
        return key;
    }

    public void setKey(String key) {
        this.key = key;
    }

    public String getValue() {
        return value;
    }

    public void setValue(String value) {
        this.value = value;
    }

    public boolean isEnabled() {
        return enabled;
    }

    public void setEnabled(boolean enabled) {
        this.enabled = enabled;
    }
}
