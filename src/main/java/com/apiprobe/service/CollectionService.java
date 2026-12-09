package com.apiprobe.service;

import java.time.Instant;
import java.util.List;

import org.springframework.stereotype.Service;

import com.apiprobe.dto.CollectionDto;
import com.apiprobe.dto.SaveCollectionDto;
import com.apiprobe.exception.NotFoundException;
import com.apiprobe.model.RequestCollection;
import com.apiprobe.repository.CollectionRepository;

/** CRUD logic for request collections (the sidebar containers). */
@Service
public class CollectionService {

    private final CollectionRepository collectionRepository;

    public CollectionService(CollectionRepository collectionRepository) {
        this.collectionRepository = collectionRepository;
    }

    public List<CollectionDto> list() {
        return collectionRepository.findAll().stream().map(this::toDto).toList();
    }

    public CollectionDto create(SaveCollectionDto request) {
        String now = Instant.now().toString();
        long id = collectionRepository.insert(request.getName().trim(),
                emptyToNull(request.getDescription()), now);
        return toDto(collectionRepository.findById(id));
    }

    public CollectionDto update(long id, SaveCollectionDto request) {
        if (collectionRepository.findById(id) == null) {
            throw new NotFoundException("Collection " + id + " was not found.");
        }
        collectionRepository.update(id, request.getName().trim(),
                emptyToNull(request.getDescription()), Instant.now().toString());
        return toDto(collectionRepository.findById(id));
    }

    /**
     * Deleting a collection also deletes its saved requests: the foreign key
     * is defined with ON DELETE CASCADE (see schema.sql).
     */
    public void delete(long id) {
        if (collectionRepository.findById(id) == null) {
            throw new NotFoundException("Collection " + id + " was not found.");
        }
        collectionRepository.delete(id);
    }

    /** Used by SavedRequestService to verify the parent collection exists. */
    public void requireExists(long collectionId) {
        if (collectionRepository.findById(collectionId) == null) {
            throw new NotFoundException("Collection " + collectionId + " was not found.");
        }
    }

    private String emptyToNull(String value) {
        return value == null || value.isBlank() ? null : value.trim();
    }

    private CollectionDto toDto(RequestCollection collection) {
        CollectionDto dto = new CollectionDto();
        dto.setId(collection.id());
        dto.setName(collection.name());
        dto.setDescription(collection.description());
        dto.setCreatedAt(collection.createdAt());
        dto.setUpdatedAt(collection.updatedAt());
        return dto;
    }
}
