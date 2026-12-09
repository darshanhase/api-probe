package com.apiprobe.controller;

import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import com.apiprobe.dto.HistoryDetailDto;
import com.apiprobe.dto.HistorySummaryDto;
import com.apiprobe.dto.PageResultDto;
import com.apiprobe.service.HistoryService;

import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;

/**
 * Read/delete access to request history.
 *
 * GET /api/history supports:
 *   ?page=0&size=20     pagination (size capped by app.request.max-page-size)
 *   &method=GET         exact method filter
 *   &status=200         exact response status filter
 *   &url=users          substring search on the requested URL
 *   &sort=executedAt    whitelisted sort field
 */
@RestController
@RequestMapping("/api/history")
@Tag(name = "History", description = "Search, open and delete executed request history")
public class HistoryController {

    private final HistoryService historyService;

    public HistoryController(HistoryService historyService) {
        this.historyService = historyService;
    }

    @Operation(summary = "Search history with pagination and filters")
    @GetMapping
    public PageResultDto<HistorySummaryDto> search(
            @RequestParam(defaultValue = "0") int page,
            @RequestParam(defaultValue = "20") int size,
            @RequestParam(required = false) String method,
            @RequestParam(required = false) Integer status,
            @RequestParam(required = false) String url,
            @RequestParam(defaultValue = "executedAt") String sort) {
        return historyService.search(page, size, method, status, url, sort);
    }

    @Operation(summary = "Open one history record (full request + response)")
    @GetMapping("/{id}")
    public HistoryDetailDto findOne(@PathVariable long id) {
        return historyService.findById(id);
    }

    @Operation(summary = "Delete one history record")
    @DeleteMapping("/{id}")
    public ResponseEntity<Void> deleteOne(@PathVariable long id) {
        historyService.delete(id);
        return ResponseEntity.noContent().build();
    }

    @Operation(summary = "Clear the complete history")
    @DeleteMapping
    public ResponseEntity<Void> deleteAll() {
        historyService.deleteAll();
        return ResponseEntity.noContent().build();
    }
}
