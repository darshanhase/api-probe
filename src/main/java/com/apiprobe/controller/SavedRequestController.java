package com.apiprobe.controller;

import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import com.apiprobe.dto.SaveSavedRequestDto;
import com.apiprobe.dto.SavedRequestDto;
import com.apiprobe.service.SavedRequestService;

import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;

/** Open / update / delete a previously saved request by its id. */
@RestController
@RequestMapping("/api/saved-requests")
@Tag(name = "Saved requests", description = "Open, update and delete saved requests")
public class SavedRequestController {

    private final SavedRequestService savedRequestService;

    public SavedRequestController(SavedRequestService savedRequestService) {
        this.savedRequestService = savedRequestService;
    }

    @Operation(summary = "Open one saved request")
    @GetMapping("/{id}")
    public SavedRequestDto findOne(@PathVariable long id) {
        return savedRequestService.findById(id);
    }

    @Operation(summary = "Update a saved request")
    @PutMapping("/{id}")
    public SavedRequestDto update(@PathVariable long id, @Valid @RequestBody SaveSavedRequestDto request) {
        return savedRequestService.update(id, request);
    }

    @Operation(summary = "Delete a saved request")
    @DeleteMapping("/{id}")
    public ResponseEntity<Void> delete(@PathVariable long id) {
        savedRequestService.delete(id);
        return ResponseEntity.noContent().build();
    }
}
