package com.apiprobe.service;

import java.time.Instant;
import java.util.List;

import org.springframework.stereotype.Service;

import com.apiprobe.dto.AuthConfigDto;
import com.apiprobe.dto.SaveSavedRequestDto;
import com.apiprobe.dto.SavedRequestDto;
import com.apiprobe.exception.NotFoundException;
import com.apiprobe.model.BodyType;
import com.apiprobe.model.SavedRequest;
import com.apiprobe.repository.SavedRequestRepository;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;

/**
 * CRUD logic for requests saved inside collections.
 *
 * Two conversion rules make saved requests safe and reloadable:
 *   1. Authentication secrets are stripped before persistence; only
 *      non-secret settings and {{placeholders}} survive.
 *   2. FORM bodies are stored as their key/value rows so the editor can
 *      re-open them, while JSON/TEXT bodies stay raw text.
 */
@Service
public class SavedRequestService {

    private final SavedRequestRepository savedRequestRepository;
    private final CollectionService collectionService;
    private final ObjectMapper objectMapper;

    public SavedRequestService(SavedRequestRepository savedRequestRepository,
                               CollectionService collectionService, ObjectMapper objectMapper) {
        this.savedRequestRepository = savedRequestRepository;
        this.collectionService = collectionService;
        this.objectMapper = objectMapper;
    }

    public List<SavedRequestDto> listByCollection(long collectionId) {
        collectionService.requireExists(collectionId);
        return savedRequestRepository.findByCollectionId(collectionId).stream()
                .map(this::toDto).toList();
    }

    public SavedRequestDto create(long collectionId, SaveSavedRequestDto request) {
        collectionService.requireExists(collectionId);
        String now = Instant.now().toString();
        SavedRequest row = new SavedRequest(null, collectionId, request.getName().trim(),
                request.getMethod().name(), request.getUrl(),
                toJson(request.getHeaders()), toJson(request.getQueryParams()),
                request.getBodyType().name(), serializeBody(request),
                toJson(withoutSecrets(request.getAuth())), toJson(request.getAssertions()),
                now, now);
        long id = savedRequestRepository.insert(row, now);
        return toDto(savedRequestRepository.findById(id));
    }

    public SavedRequestDto findById(long id) {
        SavedRequest row = savedRequestRepository.findById(id);
        if (row == null) {
            throw new NotFoundException("Saved request " + id + " was not found.");
        }
        return toDto(row);
    }

    public SavedRequestDto update(long id, SaveSavedRequestDto request) {
        SavedRequest existing = savedRequestRepository.findById(id);
        if (existing == null) {
            throw new NotFoundException("Saved request " + id + " was not found.");
        }
        SavedRequest updated = new SavedRequest(id, existing.collectionId(),
                request.getName().trim(), request.getMethod().name(), request.getUrl(),
                toJson(request.getHeaders()), toJson(request.getQueryParams()),
                request.getBodyType().name(), serializeBody(request),
                toJson(withoutSecrets(request.getAuth())), toJson(request.getAssertions()),
                existing.createdAt(), Instant.now().toString());
        savedRequestRepository.update(updated, Instant.now().toString());
        return toDto(savedRequestRepository.findById(id));
    }

    public void delete(long id) {
        if (savedRequestRepository.findById(id) == null) {
            throw new NotFoundException("Saved request " + id + " was not found.");
        }
        savedRequestRepository.delete(id);
    }

    // ---------------------------------------------------------------
    // conversion helpers
    // ---------------------------------------------------------------

    /** FORM rows are stored as JSON; JSON/TEXT stay as the typed text. */
    private String serializeBody(SaveSavedRequestDto request) {
        if (request.getBodyType() == BodyType.FORM) {
            return toJson(request.getFormFields());
        }
        return request.getBody();
    }

    /**
     * Removes secret values from the stored auth configuration.
     * Values that are {{placeholders}} are kept: they reference environment
     * variables instead of containing a real credential.
     */
    private AuthConfigDto withoutSecrets(AuthConfigDto auth) {
        if (auth == null) {
            return new AuthConfigDto();
        }
        AuthConfigDto safe = new AuthConfigDto();
        safe.setType(auth.getType());
        safe.setUsername(auth.getUsername());
        safe.setKeyName(auth.getKeyName());
        safe.setKeyLocation(auth.getKeyLocation());
        safe.setToken(placeholderOrNull(auth.getToken()));
        safe.setPassword(placeholderOrNull(auth.getPassword()));
        safe.setKeyValue(placeholderOrNull(auth.getKeyValue()));
        return safe;
    }

    private String placeholderOrNull(String value) {
        if (value == null) {
            return null;
        }
        String trimmed = value.trim();
        return trimmed.startsWith("{{") && trimmed.endsWith("}}") ? value : null;
    }

    private SavedRequestDto toDto(SavedRequest row) {
        SavedRequestDto dto = new SavedRequestDto();
        dto.setId(row.id());
        dto.setCollectionId(row.collectionId());
        dto.setName(row.name());
        dto.setMethod(com.apiprobe.model.HttpMethod.valueOf(row.method()));
        dto.setUrl(row.url());
        dto.setHeaders(parseList(row.headers(), new TypeReference<List<com.apiprobe.dto.KeyValueDto>>() {
        }));
        dto.setQueryParams(parseList(row.queryParams(), new TypeReference<List<com.apiprobe.dto.KeyValueDto>>() {
        }));
        dto.setBodyType(BodyType.valueOf(row.bodyType()));
        dto.setAuth(parseAuth(row.authConfig()));
        dto.setAssertions(parseList(row.assertions(), new TypeReference<List<com.apiprobe.dto.AssertionDto>>() {
        }));
        dto.setCreatedAt(row.createdAt());
        dto.setUpdatedAt(row.updatedAt());

        if (dto.getBodyType() == BodyType.FORM) {
            dto.setFormFields(parseList(row.requestBody(),
                    new TypeReference<List<com.apiprobe.dto.KeyValueDto>>() {
                    }));
        } else {
            dto.setRequestBody(row.requestBody());
        }
        return dto;
    }

    private AuthConfigDto parseAuth(String json) {
        if (json == null || json.isBlank()) {
            return new AuthConfigDto();
        }
        try {
            return objectMapper.readValue(json, AuthConfigDto.class);
        } catch (Exception e) {
            return new AuthConfigDto();
        }
    }

    private <T> T parseList(String json, TypeReference<T> type) {
        String text = (json == null || json.isBlank()) ? "[]" : json;
        try {
            return objectMapper.readValue(text, type);
        } catch (Exception corrupt) {
            try {
                return objectMapper.readValue("[]", type);
            } catch (Exception cannotHappen) {
                throw new IllegalStateException(cannotHappen);
            }
        }
    }

    private String toJson(Object value) {
        try {
            return objectMapper.writeValueAsString(value);
        } catch (Exception e) {
            throw new IllegalStateException("Could not serialize to JSON.", e);
        }
    }
}
