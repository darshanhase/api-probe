package com.apiprobe.controller;

import java.util.List;

import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import com.apiprobe.dto.CollectionDto;
import com.apiprobe.dto.SaveCollectionDto;
import com.apiprobe.dto.SaveSavedRequestDto;
import com.apiprobe.dto.SavedRequestDto;
import com.apiprobe.service.CollectionService;
import com.apiprobe.service.SavedRequestService;

import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;

/** Collections plus the saved requests that belong to them (1-to-many). */
@RestController
@RequestMapping("/api/collections")
@Tag(name = "Collections", description = "Organize reusable requests into collections")
public class CollectionController {

    private final CollectionService collectionService;
    private final SavedRequestService savedRequestService;

    public CollectionController(CollectionService collectionService, SavedRequestService savedRequestService) {
        this.collectionService = collectionService;
        this.savedRequestService = savedRequestService;
    }

    @Operation(summary = "List all collections")
    @GetMapping
    public List<CollectionDto> list() {
        return collectionService.list();
    }

    @Operation(summary = "Create a collection")
    @PostMapping
    public ResponseEntity<CollectionDto> create(@Valid @RequestBody SaveCollectionDto request) {
        return ResponseEntity.status(HttpStatus.CREATED).body(collectionService.create(request));
    }

    @Operation(summary = "Rename / update a collection")
    @PutMapping("/{id}")
    public CollectionDto update(@PathVariable long id, @Valid @RequestBody SaveCollectionDto request) {
        return collectionService.update(id, request);
    }

    /**
     * Deleting the collection also deletes its saved requests
     * (ON DELETE CASCADE) - the frontend must confirm this with the user.
     */
    @Operation(summary = "Delete a collection and all of its saved requests")
    @DeleteMapping("/{id}")
    public ResponseEntity<Void> delete(@PathVariable long id) {
        collectionService.delete(id);
        return ResponseEntity.noContent().build();
    }

    @Operation(summary = "List the saved requests of one collection")
    @GetMapping("/{id}/requests")
    public List<SavedRequestDto> listRequests(@PathVariable long id) {
        return savedRequestService.listByCollection(id);
    }

    @Operation(summary = "Save a new request inside a collection")
    @PostMapping("/{id}/requests")
    public ResponseEntity<SavedRequestDto> createRequest(@PathVariable long id,
                                                         @Valid @RequestBody SaveSavedRequestDto request) {
        return ResponseEntity.status(HttpStatus.CREATED).body(savedRequestService.create(id, request));
    }
}
