package com.apiprobe.service;

import java.util.List;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;

import com.apiprobe.config.RequestLimits;
import com.apiprobe.dto.HistoryDetailDto;
import com.apiprobe.dto.HistorySummaryDto;
import com.apiprobe.dto.KeyValueDto;
import com.apiprobe.dto.PageResultDto;
import com.apiprobe.exception.AppException;
import com.apiprobe.exception.ErrorCode;
import com.apiprobe.exception.NotFoundException;
import com.apiprobe.model.BodyType;
import com.apiprobe.model.HistoryEntry;
import com.apiprobe.repository.HistoryRepository;
import com.apiprobe.util.HttpStatusText;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;

/**
 * Application logic around request history:
 *   - saving a sanitized execution record (called by HttpExecutionService),
 *   - searching with pagination / filters / whitelisted sorting,
 *   - converting stored JSON columns back into DTOs when a record is opened.
 *
 * SQL itself stays in HistoryRepository - this layer decides WHAT is stored
 * and HOW records are presented, not HOW tables are queried.
 */
@Service
public class HistoryService {

    private final HistoryRepository historyRepository;
    private final ObjectMapper objectMapper;
    private final RequestLimits limits;

    public HistoryService(HistoryRepository historyRepository, ObjectMapper objectMapper, RequestLimits limits) {
        this.historyRepository = historyRepository;
        this.objectMapper = objectMapper;
        this.limits = limits;
    }

    /** Persists one execution and returns the new history id. */
    public long save(HistoryEntry entry) {
        return historyRepository.insert(entry);
    }

    /**
     * One page of history.
     *
     * @param page zero-based page number
     * @param size page size (clamped to app.request.max-page-size)
     * @param sort whitelist field: executedAt | responseTimeMs | statusCode
     */
    public PageResultDto<HistorySummaryDto> search(int page, int size, String method,
                                                   Integer status, String urlContains, String sort) {
        if (page < 0) {
            throw new AppException(ErrorCode.VALIDATION_ERROR, "Page number must be 0 or greater.");
        }
        if (size < 1) {
            throw new AppException(ErrorCode.VALIDATION_ERROR, "Page size must be at least 1.");
        }
        // Sort fields are whitelisted: unknown values are rejected instead of
        // silently ignored (and never reach the SQL string).
        if (sort != null && !sort.isBlank()
                && !List.of("executedAt", "responseTimeMs", "statusCode").contains(sort)) {
            throw new AppException(ErrorCode.VALIDATION_ERROR,
                    "Unsupported sort field '" + sort + "'. Use executedAt, responseTimeMs or statusCode.");
        }
        size = Math.min(size, limits.maxPageSize());

        var filter = new HistoryRepository.HistoryFilter(method, status, urlContains);
        List<HistoryEntry> rows = historyRepository.search(filter, sort, page, size);
        long total = historyRepository.count(filter);
        int totalPages = (int) Math.ceil((double) total / size);

        List<HistorySummaryDto> content = rows.stream().map(this::toSummary).toList();
        return new PageResultDto<>(content, page, size, total, totalPages);
    }

    /** Full record for the "Open" action. */
    public HistoryDetailDto findById(long id) {
        HistoryEntry entry = historyRepository.findById(id);
        if (entry == null) {
            throw new NotFoundException("History record " + id + " was not found.");
        }
        return toDetail(entry);
    }

    /** Deletes one record; deleting a missing record is reported as 404. */
    public void delete(long id) {
        HistoryEntry entry = historyRepository.findById(id);
        if (entry == null) {
            throw new NotFoundException("History record " + id + " was not found.");
        }
        historyRepository.deleteById(id);
    }

    public void deleteAll() {
        historyRepository.deleteAll();
    }

    // ---------------------------------------------------------------
    // mapping helpers
    // ---------------------------------------------------------------

    private HistorySummaryDto toSummary(HistoryEntry entry) {
        HistorySummaryDto dto = new HistorySummaryDto();
        dto.setId(entry.id());
        dto.setMethod(entry.method());
        dto.setUrl(entry.url());
        dto.setStatusCode(entry.responseStatus());
        dto.setResponseTimeMs(entry.responseTimeMs());
        dto.setResponseSizeBytes(entry.responseSizeBytes());
        dto.setExecutedAt(entry.executedAt());
        dto.setErrorMessage(entry.errorMessage());
        return dto;
    }

    private HistoryDetailDto toDetail(HistoryEntry entry) {
        HistoryDetailDto dto = new HistoryDetailDto();
        dto.setId(entry.id());
        dto.setMethod(entry.method());
        dto.setUrl(entry.url());
        dto.setQueryParams(parseList(entry.queryParams(), new TypeReference<List<KeyValueDto>>() {
        }));
        dto.setHeaders(parseList(entry.requestHeaders(), new TypeReference<List<KeyValueDto>>() {
        }));
        dto.setBodyType(entry.bodyType());
        dto.setStatusCode(entry.responseStatus());
        dto.setStatusText(HttpStatusText.of(entry.responseStatus()));
        dto.setResponseTimeMs(entry.responseTimeMs());
        dto.setResponseSizeBytes(entry.responseSizeBytes());
        dto.setResponseHeaders(parseMap(entry.responseHeaders()));
        dto.setAssertionResults(parseList(entry.assertionResults(),
                new TypeReference<List<com.apiprobe.dto.AssertionResultDto>>() {
                }));
        dto.setErrorMessage(entry.errorMessage());
        dto.setExecutedAt(entry.executedAt());
        dto.setPayloadsStored(entry.requestBody() != null || entry.responseBody() != null);

        // FORM bodies are stored as JSON rows; JSON/TEXT bodies stay raw text.
        if (BodyType.FORM.name().equals(entry.bodyType())) {
            dto.setFormFields(parseList(entry.requestBody(), new TypeReference<List<KeyValueDto>>() {
            }));
        } else {
            dto.setRequestBody(entry.requestBody());
        }
        dto.setResponseBody(entry.responseBody());
        return dto;
    }

    /** Parses a JSON column; corrupt/absent data degrades to an empty list instead of a 500. */
    private <T> T parseList(String json, TypeReference<T> type) {
        String text = (json == null || json.isBlank()) ? "[]" : json;
        try {
            return objectMapper.readValue(text, type);
        } catch (Exception corruptJson) {
            try {
                return objectMapper.readValue("[]", type);
            } catch (Exception cannotHappen) {
                throw new IllegalStateException(cannotHappen);
            }
        }
    }

    private java.util.Map<String, List<String>> parseMap(String json) {
        if (json == null || json.isBlank()) {
            return java.util.Map.of();
        }
        try {
            return objectMapper.readValue(json, new TypeReference<java.util.Map<String, List<String>>>() {
            });
        } catch (Exception e) {
            return java.util.Map.of();
        }
    }
}
