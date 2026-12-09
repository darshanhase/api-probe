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

import com.apiprobe.dto.EnvironmentDto;
import com.apiprobe.dto.SaveEnvironmentDto;
import com.apiprobe.service.EnvironmentService;

import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;

/** CRUD for environments that provide {{variable}} values at execution time. */
@RestController
@RequestMapping("/api/environments")
@Tag(name = "Environments", description = "Manage environments and their variables")
public class EnvironmentController {

    private final EnvironmentService environmentService;

    public EnvironmentController(EnvironmentService environmentService) {
        this.environmentService = environmentService;
    }

    @Operation(summary = "List all environments (secret values are never returned)")
    @GetMapping
    public List<EnvironmentDto> list() {
        return environmentService.list();
    }

    @Operation(summary = "Create an environment")
    @PostMapping
    public ResponseEntity<EnvironmentDto> create(@Valid @RequestBody SaveEnvironmentDto request) {
        return ResponseEntity.status(HttpStatus.CREATED).body(environmentService.create(request));
    }

    @Operation(summary = "Update an environment (secret values are stripped again)")
    @PutMapping("/{id}")
    public EnvironmentDto update(@PathVariable long id, @Valid @RequestBody SaveEnvironmentDto request) {
        return environmentService.update(id, request);
    }

    @Operation(summary = "Delete an environment")
    @DeleteMapping("/{id}")
    public ResponseEntity<Void> delete(@PathVariable long id) {
        environmentService.delete(id);
        return ResponseEntity.noContent().build();
    }
}
