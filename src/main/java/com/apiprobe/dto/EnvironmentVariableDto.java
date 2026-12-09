package com.apiprobe.dto;

/**
 * One key/value definition inside an environment.
 *
 * `secret = true` means: this value is supplied only in memory while a
 * request executes and must never be written to SQLite or logs.
 */
public class EnvironmentVariableDto {

    private String name;
    private String value = "";
    private boolean secret;

    public EnvironmentVariableDto() {
    }

    public EnvironmentVariableDto(String name, String value, boolean secret) {
        this.name = name;
        this.value = value;
        this.secret = secret;
    }

    public String getName() {
        return name;
    }

    public void setName(String name) {
        this.name = name;
    }

    public String getValue() {
        return value;
    }

    public void setValue(String value) {
        this.value = value;
    }

    public boolean isSecret() {
        return secret;
    }

    public void setSecret(boolean secret) {
        this.secret = secret;
    }
}
