package com.apiprobe.dto;

import java.util.ArrayList;
import java.util.List;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;

/**
 * Payload for POST/PUT /api/environments.
 *
 * Secret variables follow a strict rule:
 *   - secret = true  -> `value` is NEVER persisted. On save the backend
 *     overwrites it with an empty string; the real value is supplied at
 *     execution time through ExecuteRequestDto.runtimeVariables.
 *   - secret = false -> value is stored as normal JSON in SQLite.
 */
public class SaveEnvironmentDto {

    @NotBlank(message = "Environment name is required")
    private String name;

    @NotNull(message = "Variables are required (use an empty list for none)")
    private List<EnvironmentVariableDto> variables = new ArrayList<>();

    public String getName() {
        return name;
    }

    public void setName(String name) {
        this.name = name;
    }

    public List<EnvironmentVariableDto> getVariables() {
        return variables;
    }

    public void setVariables(List<EnvironmentVariableDto> variables) {
        this.variables = variables;
    }
}
