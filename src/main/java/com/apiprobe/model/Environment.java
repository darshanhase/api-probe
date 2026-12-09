package com.apiprobe.model;

/**
 * Database entity for one row of the environments table.
 *
 * @param id         primary key
 * @param name       environment name, e.g. "Development"
 * @param variables  JSON array of {name, value, secret} objects
 * @param createdAt  UTC ISO-8601
 * @param updatedAt  UTC ISO-8601
 */
public record Environment(
        Long id,
        String name,
        String variables,
        String createdAt,
        String updatedAt
) {
}
