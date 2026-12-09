package com.apiprobe.repository;

import java.sql.PreparedStatement;
import java.sql.Statement;
import java.util.ArrayList;
import java.util.List;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.support.GeneratedKeyHolder;
import org.springframework.jdbc.support.KeyHolder;
import org.springframework.stereotype.Repository;

import com.apiprobe.model.HistoryEntry;

/**
 * All SQL that touches request_history lives here.
 *
 * Rules followed by every method:
 *   - parameterized queries only ("?" placeholders) -> SQL injection safe,
 *   - sort columns come from a whitelist -> the frontend can never inject SQL,
 *   - the class contains no business logic, it only maps rows <-> objects.
 */
@Repository
public class HistoryRepository {

    private static final String INSERT_SQL = """
            INSERT INTO request_history
                (method, url, query_params, request_headers, body_type, request_body,
                 response_status, response_headers, response_body, response_time_ms,
                 response_size_bytes, assertion_results, error_message, executed_at)
            VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)
            """;

    private final JdbcTemplate jdbcTemplate;

    public HistoryRepository(JdbcTemplate jdbcTemplate) {
        this.jdbcTemplate = jdbcTemplate;
    }

    /** Inserts one execution record and returns its generated id. */
    public long insert(HistoryEntry entry) {
        KeyHolder keyHolder = new GeneratedKeyHolder();
        jdbcTemplate.update(connection -> {
            PreparedStatement ps = connection.prepareStatement(INSERT_SQL, Statement.RETURN_GENERATED_KEYS);
            ps.setString(1, entry.method());
            ps.setString(2, entry.url());
            ps.setString(3, entry.queryParams());
            ps.setString(4, entry.requestHeaders());
            ps.setString(5, entry.bodyType());
            ps.setString(6, entry.requestBody());
            ps.setObject(7, entry.responseStatus());
            ps.setString(8, entry.responseHeaders());
            ps.setString(9, entry.responseBody());
            ps.setObject(10, entry.responseTimeMs());
            ps.setObject(11, entry.responseSizeBytes());
            ps.setString(12, entry.assertionResults());
            ps.setString(13, entry.errorMessage());
            ps.setString(14, entry.executedAt());
            return ps;
        }, keyHolder);
        return keyHolder.getKey().longValue();
    }

    /** Optional filters; every field maps to one parameterized condition. */
    public record HistoryFilter(String method, Integer status, String urlContains) {
    }

    /** Whitelisted sort options - never interpolate frontend strings into SQL. */
    private static final java.util.Map<String, String> SORT_COLUMNS = java.util.Map.of(
            "executedAt", "executed_at",
            "responseTimeMs", "response_time_ms",
            "statusCode", "response_status");

    /**
     * One page of history, newest first by default.
     * ORDER BY always ends with ", id DESC" so equal timestamps keep a stable order.
     */
    public List<HistoryEntry> search(HistoryFilter filter, String sortField, int page, int size) {
        StringBuilder sql = new StringBuilder("""
                SELECT id, method, url, query_params, request_headers, body_type, request_body,
                       response_status, response_headers, response_body, response_time_ms,
                       response_size_bytes, assertion_results, error_message, executed_at
                FROM request_history
                """);
        List<Object> params = new ArrayList<>();
        appendWhere(sql, params, filter);
        sql.append(" ORDER BY ")
                .append(SORT_COLUMNS.getOrDefault(sortField, "executed_at"))
                .append(" DESC, id DESC LIMIT ? OFFSET ?");
        params.add(size);
        params.add(page * size);
        return jdbcTemplate.query(sql.toString(), this::mapRow, params.toArray());
    }

    /** Total matching rows - needed to calculate the number of pages. */
    public long count(HistoryFilter filter) {
        StringBuilder sql = new StringBuilder("SELECT COUNT(*) FROM request_history");
        List<Object> params = new ArrayList<>();
        appendWhere(sql, params, filter);
        Long count = jdbcTemplate.queryForObject(sql.toString(), Long.class, params.toArray());
        return count == null ? 0 : count;
    }

    public HistoryEntry findById(long id) {
        String sql = """
                SELECT id, method, url, query_params, request_headers, body_type, request_body,
                       response_status, response_headers, response_body, response_time_ms,
                       response_size_bytes, assertion_results, error_message, executed_at
                FROM request_history WHERE id = ?
                """;
        List<HistoryEntry> rows = jdbcTemplate.query(sql, this::mapRow, id);
        return rows.isEmpty() ? null : rows.get(0);
    }

    public void deleteById(long id) {
        jdbcTemplate.update("DELETE FROM request_history WHERE id = ?", id);
    }

    public void deleteAll() {
        jdbcTemplate.update("DELETE FROM request_history");
    }

    // ---------------------------------------------------------------
    // helpers
    // ---------------------------------------------------------------

    /** Builds "WHERE method = ? AND ..." and collects the matching values. */
    private void appendWhere(StringBuilder sql, List<Object> params, HistoryFilter filter) {
        List<String> conditions = new ArrayList<>();
        if (filter != null && filter.method() != null && !filter.method().isBlank()) {
            conditions.add("method = ?");
            params.add(filter.method());
        }
        if (filter != null && filter.status() != null) {
            conditions.add("response_status = ?");
            params.add(filter.status());
        }
        if (filter != null && filter.urlContains() != null && !filter.urlContains().isBlank()) {
            // Escape LIKE wildcards so "100%" does not match everything.
            String escaped = filter.urlContains()
                    .replace("\\", "\\\\").replace("%", "\\%").replace("_", "\\_");
            conditions.add("url LIKE ? ESCAPE '\\'");
            params.add("%" + escaped + "%");
        }
        if (!conditions.isEmpty()) {
            sql.append(" WHERE ").append(String.join(" AND ", conditions));
        }
    }

    private HistoryEntry mapRow(java.sql.ResultSet rs, int rowNum) throws java.sql.SQLException {
        return new HistoryEntry(
                rs.getLong("id"),
                rs.getString("method"),
                rs.getString("url"),
                rs.getString("query_params"),
                rs.getString("request_headers"),
                rs.getString("body_type"),
                rs.getString("request_body"),
                intOrNull(rs, "response_status"),
                rs.getString("response_headers"),
                rs.getString("response_body"),
                longOrNull(rs, "response_time_ms"),
                longOrNull(rs, "response_size_bytes"),
                rs.getString("assertion_results"),
                rs.getString("error_message"),
                rs.getString("executed_at"));
    }

    /**
     * SQLite may return Integer OR Long from getObject() depending on the
     * value size, so we read through typed getters and check wasNull().
     */
    private Integer intOrNull(java.sql.ResultSet rs, String column) throws java.sql.SQLException {
        int value = rs.getInt(column);
        return rs.wasNull() ? null : value;
    }

    private Long longOrNull(java.sql.ResultSet rs, String column) throws java.sql.SQLException {
        long value = rs.getLong(column);
        return rs.wasNull() ? null : value;
    }
}
