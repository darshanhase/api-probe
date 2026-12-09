package com.apiprobe.dto;

import jakarta.validation.constraints.NotBlank;

/** Payload for POST/PUT /api/collections. */
public class SaveCollectionDto {

    @NotBlank(message = "Collection name is required")
    private String name;

    private String description = "";

    public SaveCollectionDto() {
    }

    public String getName() {
        return name;
    }

    public void setName(String name) {
        this.name = name;
    }

    public String getDescription() {
        return description;
    }

    public void setDescription(String description) {
        this.description = description;
    }
}
