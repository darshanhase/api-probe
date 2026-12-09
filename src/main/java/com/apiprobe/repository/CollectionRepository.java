package com.apiprobe.repository;

import java.sql.PreparedStatement;
import java.sql.Statement;
import java.util.List;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.RowMapper;
import org.springframework.jdbc.support.GeneratedKeyHolder;
import org.springframework.stereotype.Repository;

import com.apiprobe.model.RequestCollection;

/** SQL for the collections table (parameterized queries only). */
@Repository
public class CollectionRepository {

    private static final String COLUMNS = "id, name, description, created_at, updated_at";

    private static final RowMapper<RequestCollection> ROW_MAPPER = (rs, rowNum) -> new RequestCollection(
            rs.getLong("id"),
            rs.getString("name"),
            rs.getString("description"),
            rs.getString("created_at"),
            rs.getString("updated_at"));

    private final JdbcTemplate jdbcTemplate;

    public CollectionRepository(JdbcTemplate jdbcTemplate) {
        this.jdbcTemplate = jdbcTemplate;
    }

    public List<RequestCollection> findAll() {
        return jdbcTemplate.query("SELECT " + COLUMNS + " FROM collections ORDER BY name", ROW_MAPPER);
    }

    public RequestCollection findById(long id) {
        List<RequestCollection> rows = jdbcTemplate.query(
                "SELECT " + COLUMNS + " FROM collections WHERE id = ?", ROW_MAPPER, id);
        return rows.isEmpty() ? null : rows.get(0);
    }

    public long insert(String name, String description, String now) {
        GeneratedKeyHolder keyHolder = new GeneratedKeyHolder();
        jdbcTemplate.update(connection -> {
            PreparedStatement ps = connection.prepareStatement(
                    "INSERT INTO collections (name, description, created_at, updated_at) VALUES (?, ?, ?, ?)",
                    Statement.RETURN_GENERATED_KEYS);
            ps.setString(1, name);
            ps.setString(2, description);
            ps.setString(3, now);
            ps.setString(4, now);
            return ps;
        }, keyHolder);
        return keyHolder.getKey().longValue();
    }

    public void update(long id, String name, String description, String now) {
        jdbcTemplate.update(
                "UPDATE collections SET name = ?, description = ?, updated_at = ? WHERE id = ?",
                name, description, now, id);
    }

    /**
     * Deletes the collection. Its saved requests disappear too because the
     * foreign key in saved_requests is defined with ON DELETE CASCADE
     * (enabled per connection by PRAGMA foreign_keys=ON).
     */
    public void delete(long id) {
        jdbcTemplate.update("DELETE FROM collections WHERE id = ?", id);
    }
}
