package com.apiprobe.repository;

import java.sql.PreparedStatement;
import java.sql.Statement;
import java.util.List;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.RowMapper;
import org.springframework.jdbc.support.GeneratedKeyHolder;
import org.springframework.stereotype.Repository;

import com.apiprobe.model.SavedRequest;

/** SQL for the saved_requests table (parameterized queries only). */
@Repository
public class SavedRequestRepository {

    private static final String COLUMNS = """
            id, collection_id, name, method, url, headers, query_params,
            body_type, request_body, auth_config, assertions, created_at, updated_at""";

    private static final RowMapper<SavedRequest> ROW_MAPPER = (rs, rowNum) -> new SavedRequest(
            rs.getLong("id"),
            rs.getLong("collection_id"),
            rs.getString("name"),
            rs.getString("method"),
            rs.getString("url"),
            rs.getString("headers"),
            rs.getString("query_params"),
            rs.getString("body_type"),
            rs.getString("request_body"),
            rs.getString("auth_config"),
            rs.getString("assertions"),
            rs.getString("created_at"),
            rs.getString("updated_at"));

    private final JdbcTemplate jdbcTemplate;

    public SavedRequestRepository(JdbcTemplate jdbcTemplate) {
        this.jdbcTemplate = jdbcTemplate;
    }

    public List<SavedRequest> findByCollectionId(long collectionId) {
        return jdbcTemplate.query(
                "SELECT " + COLUMNS + " FROM saved_requests WHERE collection_id = ? ORDER BY name",
                ROW_MAPPER, collectionId);
    }

    public SavedRequest findById(long id) {
        List<SavedRequest> rows = jdbcTemplate.query(
                "SELECT " + COLUMNS + " FROM saved_requests WHERE id = ?", ROW_MAPPER, id);
        return rows.isEmpty() ? null : rows.get(0);
    }

    public long insert(SavedRequest request, String now) {
        GeneratedKeyHolder keyHolder = new GeneratedKeyHolder();
        jdbcTemplate.update(connection -> {
            PreparedStatement ps = connection.prepareStatement(
                    """
                    INSERT INTO saved_requests
                        (collection_id, name, method, url, headers, query_params,
                         body_type, request_body, auth_config, assertions, created_at, updated_at)
                    VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)
                    """,
                    Statement.RETURN_GENERATED_KEYS);
            ps.setLong(1, request.collectionId());
            ps.setString(2, request.name());
            ps.setString(3, request.method());
            ps.setString(4, request.url());
            ps.setString(5, request.headers());
            ps.setString(6, request.queryParams());
            ps.setString(7, request.bodyType());
            ps.setString(8, request.requestBody());
            ps.setString(9, request.authConfig());
            ps.setString(10, request.assertions());
            ps.setString(11, now);
            ps.setString(12, now);
            return ps;
        }, keyHolder);
        return keyHolder.getKey().longValue();
    }

    public void update(SavedRequest request, String now) {
        jdbcTemplate.update(
                """
                UPDATE saved_requests SET
                    name = ?, method = ?, url = ?, headers = ?, query_params = ?,
                    body_type = ?, request_body = ?, auth_config = ?, assertions = ?, updated_at = ?
                WHERE id = ?
                """,
                request.name(), request.method(), request.url(), request.headers(),
                request.queryParams(), request.bodyType(), request.requestBody(),
                request.authConfig(), request.assertions(), now, request.id());
    }

    public void delete(long id) {
        jdbcTemplate.update("DELETE FROM saved_requests WHERE id = ?", id);
    }
}
