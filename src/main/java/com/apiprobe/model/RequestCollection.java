package com.apiprobe.model;

/**
 * Database entity for one row of the collections table.
 * Named RequestCollection to avoid clashing with java.util.Collection.
 *
 * @param id          primary key
 * @param name        collection name, e.g. "Banking API"
 * @param description optional description
 * @param createdAt   UTC ISO-8601
 * @param updatedAt   UTC ISO-8601
 */
public record RequestCollection(
        Long id,
        String name,
        String description,
        String createdAt,
        String updatedAt
) {
}
