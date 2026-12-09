package com.apiprobe.repository;

import java.sql.PreparedStatement;
import java.sql.Statement;
import java.util.List;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.RowMapper;
import org.springframework.jdbc.support.GeneratedKeyHolder;
import org.springframework.stereotype.Repository;

import com.apiprobe.model.Environment;

/**
 * SQL for the environments table. Parameterized queries only.
 */
@Repository
public class EnvironmentRepository {

    private static final String COLUMNS = "id, name, variables, created_at, updated_at";

    private static final RowMapper<Environment> ROW_MAPPER = (rs, rowNum) -> new Environment(
            rs.getLong("id"),
            rs.getString("name"),
            rs.getString("variables"),
            rs.getString("created_at"),
            rs.getString("updated_at"));

    private final JdbcTemplate jdbcTemplate;

    public EnvironmentRepository(JdbcTemplate jdbcTemplate) {
        this.jdbcTemplate = jdbcTemplate;
    }

    public List<Environment> findAll() {
        return jdbcTemplate.query("SELECT " + COLUMNS + " FROM environments ORDER BY name", ROW_MAPPER);
    }

    public Environment findById(long id) {
        List<Environment> rows = jdbcTemplate.query(
                "SELECT " + COLUMNS + " FROM environments WHERE id = ?", ROW_MAPPER, id);
        return rows.isEmpty() ? null : rows.get(0);
    }

    public long insert(String name, String variablesJson, String now) {
        // KeyHolder reads the generated key from the SAME statement execution,
        // so no second query (and therefore no second connection) is needed.
        GeneratedKeyHolder keyHolder = new GeneratedKeyHolder();
        jdbcTemplate.update(connection -> {
            PreparedStatement ps = connection.prepareStatement(
                    "INSERT INTO environments (name, variables, created_at, updated_at) VALUES (?, ?, ?, ?)",
                    Statement.RETURN_GENERATED_KEYS);
            ps.setString(1, name);
            ps.setString(2, variablesJson);
            ps.setString(3, now);
            ps.setString(4, now);
            return ps;
        }, keyHolder);
        return keyHolder.getKey().longValue();
    }

    public void update(long id, String name, String variablesJson, String now) {
        jdbcTemplate.update(
                "UPDATE environments SET name = ?, variables = ?, updated_at = ? WHERE id = ?",
                name, variablesJson, now, id);
    }

    public void delete(long id) {
        jdbcTemplate.update("DELETE FROM environments WHERE id = ?", id);
    }
}
