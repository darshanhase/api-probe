package com.apiprobe.dto;

import java.util.ArrayList;
import java.util.List;

/**
 * Environment returned by GET /api/environments and the CRUD endpoints.
 * Secret variables come back with an empty value by design.
 */
public class EnvironmentDto {

    private Long id;
    private String name;
    private List<EnvironmentVariableDto> variables = new ArrayList<>();
    private String createdAt;
    private String updatedAt;

    public EnvironmentDto() {
    }

    public Long getId() {
        return id;
    }

    public void setId(Long id) {
        this.id = id;
    }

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

    public String getCreatedAt() {
        return createdAt;
    }

    public void setCreatedAt(String createdAt) {
        this.createdAt = createdAt;
    }

    public String getUpdatedAt() {
        return updatedAt;
    }

    public void setUpdatedAt(String updatedAt) {
        this.updatedAt = updatedAt;
    }
}
