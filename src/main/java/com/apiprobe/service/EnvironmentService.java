package com.apiprobe.service;

import java.time.Instant;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import org.springframework.stereotype.Service;

import com.apiprobe.dto.EnvironmentDto;
import com.apiprobe.dto.EnvironmentVariableDto;
import com.apiprobe.dto.SaveEnvironmentDto;
import com.apiprobe.exception.NotFoundException;
import com.apiprobe.model.Environment;
import com.apiprobe.repository.EnvironmentRepository;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;

/**
 * Environment CRUD plus the variable map used for {{variable}} substitution.
 *
 * Secret variables (secret = true) are stripped before persistence: the
 * database only remembers that the key EXISTS, never its value. At execution
 * time the browser sends the real values in runtimeVariables, which are
 * merged into the map in memory and then discarded.
 */
@Service
public class EnvironmentService {

    private final EnvironmentRepository environmentRepository;
    private final ObjectMapper objectMapper;

    public EnvironmentService(EnvironmentRepository environmentRepository, ObjectMapper objectMapper) {
        this.environmentRepository = environmentRepository;
        this.objectMapper = objectMapper;
    }

    public List<EnvironmentDto> list() {
        return environmentRepository.findAll().stream().map(this::toDto).toList();
    }

    public EnvironmentDto findById(long id) {
        Environment environment = environmentRepository.findById(id);
        if (environment == null) {
            throw new NotFoundException("Environment " + id + " was not found.");
        }
        return toDto(environment);
    }

    public EnvironmentDto create(SaveEnvironmentDto request) {
        String now = Instant.now().toString();
        long id = environmentRepository.insert(
                request.getName().trim(), serializeWithoutSecrets(request.getVariables()), now);
        return findById(id);
    }

    public EnvironmentDto update(long id, SaveEnvironmentDto request) {
        if (environmentRepository.findById(id) == null) {
            throw new NotFoundException("Environment " + id + " was not found.");
        }
        String now = Instant.now().toString();
        environmentRepository.update(id, request.getName().trim(),
                serializeWithoutSecrets(request.getVariables()), now);
        return findById(id);
    }

    public void delete(long id) {
        if (environmentRepository.findById(id) == null) {
            throw new NotFoundException("Environment " + id + " was not found.");
        }
        environmentRepository.delete(id);
    }

    /**
     * Builds the variable map used to resolve {{placeholders}} for one execution.
     *
     *   map = non-secret stored values
     *       + runtime secret values supplied by the browser (they win on conflict)
     *
     * Secret keys without a runtime value are present with a null value so the
     * resolver can say "secret variable has no value" instead of "not defined".
     *
     * @return an empty map when no environment is selected (then no
     *         substitution happens at all)
     */
    public Map<String, String> buildVariableMap(Long environmentId, Map<String, String> runtimeValues) {
        if (environmentId == null) {
            return Map.of();
        }
        Environment environment = environmentRepository.findById(environmentId);
        if (environment == null) {
            throw new NotFoundException("Environment " + environmentId + " was not found.");
        }

        List<EnvironmentVariableDto> variables = parseVariables(environment.variables());
        Map<String, String> map = new HashMap<>();
        for (EnvironmentVariableDto variable : variables) {
            if (variable.getName() == null || variable.getName().isBlank()) {
                continue;
            }
            if (variable.isSecret()) {
                // Placeholder only - the real value must come from runtimeValues.
                map.put(variable.getName(), null);
            } else {
                map.put(variable.getName(), variable.getValue() == null ? "" : variable.getValue());
            }
        }
        if (runtimeValues != null) {
            runtimeValues.forEach((key, value) -> {
                if (value != null && !value.isBlank()) {
                    map.put(key, value);
                }
            });
        }
        return map;
    }

    // ---------------------------------------------------------------
    // helpers
    // ---------------------------------------------------------------

    /** Serializes variables to JSON, forcibly clearing every secret value. */
    private String serializeWithoutSecrets(List<EnvironmentVariableDto> variables) {
        try {
            List<EnvironmentVariableDto> safe = variables.stream()
                    .map(variable -> new EnvironmentVariableDto(
                            variable.getName().trim(),
                            variable.isSecret() ? "" : (variable.getValue() == null ? "" : variable.getValue()),
                            variable.isSecret()))
                    .toList();
            return objectMapper.writeValueAsString(safe);
        } catch (Exception e) {
            throw new IllegalStateException("Could not serialize environment variables.", e);
        }
    }

    private List<EnvironmentVariableDto> parseVariables(String json) {
        if (json == null || json.isBlank()) {
            return List.of();
        }
        try {
            return objectMapper.readValue(json, new TypeReference<List<EnvironmentVariableDto>>() {
            });
        } catch (Exception e) {
            return List.of();
        }
    }

    private EnvironmentDto toDto(Environment environment) {
        EnvironmentDto dto = new EnvironmentDto();
        dto.setId(environment.id());
        dto.setName(environment.name());
        dto.setVariables(parseVariables(environment.variables()));
        dto.setCreatedAt(environment.createdAt());
        dto.setUpdatedAt(environment.updatedAt());
        return dto;
    }
}
