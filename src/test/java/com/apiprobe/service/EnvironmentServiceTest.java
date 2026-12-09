package com.apiprobe.service;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;

import com.apiprobe.dto.EnvironmentDto;
import com.apiprobe.dto.EnvironmentVariableDto;
import com.apiprobe.dto.SaveEnvironmentDto;
import com.apiprobe.exception.NotFoundException;

/**
 * Environment storage/retrieval tests (integration against SQLite).
 *
 * The most important rule under test: a variable marked secret=true is
 * NEVER persisted with its value - the database only remembers that the
 * key exists.
 */
@SpringBootTest(properties = "spring.datasource.url=jdbc:sqlite:target/apiprobe-test.db")
class EnvironmentServiceTest {

    @Autowired
    private EnvironmentService environmentService;

    @Autowired
    private JdbcTemplate jdbcTemplate;

    @BeforeEach
    void cleanDatabase() {
        jdbcTemplate.update("DELETE FROM environments");
    }

    private static SaveEnvironmentDto environment(String name, EnvironmentVariableDto... vars) {
        SaveEnvironmentDto dto = new SaveEnvironmentDto();
        dto.setName(name);
        dto.setVariables(List.of(vars));
        return dto;
    }

    @Test
    void environmentStorageAndRetrieval() {
        EnvironmentDto created = environmentService.create(environment("Local Dev",
                new EnvironmentVariableDto("base_url", "http://localhost:9099", false),
                new EnvironmentVariableDto("api_version", "v2", false)));

        assertTrue(created.getId() > 0);
        EnvironmentDto loaded = environmentService.findById(created.getId());
        assertEquals("Local Dev", loaded.getName());
        assertEquals(2, loaded.getVariables().size());
        assertEquals("http://localhost:9099", loaded.getVariables().get(0).getValue());
    }

    @Test
    void secretVariableValuesAreNeverPersisted() {
        EnvironmentDto created = environmentService.create(environment("Prod",
                new EnvironmentVariableDto("api_token", "super-secret-value", true),
                new EnvironmentVariableDto("region", "eu-west-1", false)));

        // The API must echo the variable definition back (value emptied)...
        EnvironmentVariableDto secret = created.getVariables().get(0);
        assertTrue(secret.isSecret());
        assertEquals("", secret.getValue());

        // ...and the raw JSON in SQLite must not contain the real value.
        String rawJson = jdbcTemplate.queryForObject(
                "SELECT variables FROM environments WHERE id = ?", String.class, created.getId());
        assertFalse(rawJson.contains("super-secret-value"));
        assertTrue(rawJson.contains("api_token"));
    }

    @Test
    void variableMapCombinesStoredAndRuntimeValues() {
        EnvironmentDto created = environmentService.create(environment("Staging",
                new EnvironmentVariableDto("base_url", "http://localhost:9099", false),
                new EnvironmentVariableDto("api_token", "", true)));

        Map<String, String> map = environmentService.buildVariableMap(
                created.getId(), Map.of("api_token", "runtime-only-value"));

        assertEquals("http://localhost:9099", map.get("base_url"));
        // Runtime value wins and exists only in memory for this call.
        assertEquals("runtime-only-value", map.get("api_token"));
    }

    @Test
    void secretWithoutRuntimeValueIsNullSoTheResolverCanExplainIt() {
        EnvironmentDto created = environmentService.create(environment("Staging",
                new EnvironmentVariableDto("api_token", "", true)));

        Map<String, String> map = environmentService.buildVariableMap(created.getId(), Map.of());
        assertTrue(map.containsKey("api_token"));
        assertNull(map.get("api_token")); // placeholder: "no value supplied"
    }

    @Test
    void noEnvironmentSelectedMeansNoSubstitution() {
        Map<String, String> map = environmentService.buildVariableMap(null, Map.of("a", "b"));
        assertTrue(map.isEmpty());
    }

    @Test
    void unknownEnvironmentIsReportedAsNotFound() {
        assertThrows(NotFoundException.class,
                () -> environmentService.findById(999_999L));
        assertThrows(NotFoundException.class,
                () -> environmentService.buildVariableMap(999_999L, Map.of()));
    }
}
