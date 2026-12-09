package com.apiprobe.repository;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.List;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;

import com.apiprobe.model.HistoryEntry;
import com.apiprobe.model.RequestCollection;
import com.apiprobe.model.SavedRequest;

/**
 * Repository integration tests against a temporary SQLite file
 * (target/apiprobe-test.db - separate from the development database).
 *
 * The full Spring context is started so that schema.sql runs and the
 * Hikari pool enables PRAGMA foreign_keys=ON (needed for cascade tests).
 */
@SpringBootTest(properties = "spring.datasource.url=jdbc:sqlite:target/apiprobe-test.db")
class RepositoryIntegrationTest {

    @Autowired
    private HistoryRepository historyRepository;

    @Autowired
    private CollectionRepository collectionRepository;

    @Autowired
    private SavedRequestRepository savedRequestRepository;

    @Autowired
    private JdbcTemplate jdbcTemplate;

    /** Empty the tables so every test starts from a known state. */
    @BeforeEach
    void cleanDatabase() {
        jdbcTemplate.update("DELETE FROM saved_requests");
        jdbcTemplate.update("DELETE FROM collections");
        jdbcTemplate.update("DELETE FROM request_history");
    }

    private static HistoryEntry sampleEntry(String url, Integer status) {
        return new HistoryEntry(
                null, "GET", url, "[]", "[]", "NONE", null,
                status, "{}", null, 42L, 128L, "[]", null,
                "2026-01-01T10:00:00Z");
    }

    // ---------------------------------------------------------------
    // request_history
    // ---------------------------------------------------------------

    @Test
    void historyInsertionAndRetrieval() {
        long id = historyRepository.insert(sampleEntry("https://api.example.com/users", 200));
        assertTrue(id > 0);

        HistoryEntry loaded = historyRepository.findById(id);
        assertNotNull(loaded);
        assertEquals("GET", loaded.method());
        assertEquals("https://api.example.com/users", loaded.url());
        assertEquals(200, loaded.responseStatus());
        assertEquals(42L, loaded.responseTimeMs());
        assertEquals("2026-01-01T10:00:00Z", loaded.executedAt());
    }

    @Test
    void historyPaginationReturnsPagesInOrderWithCorrectTotals() {
        for (int i = 0; i < 5; i++) {
            historyRepository.insert(sampleEntry("https://api.example.com/item/" + i, 200));
        }
        var filter = new HistoryRepository.HistoryFilter(null, null, null);

        List<HistoryEntry> page0 = historyRepository.search(filter, "executedAt", 0, 2);
        List<HistoryEntry> page2 = historyRepository.search(filter, "executedAt", 2, 2);

        assertEquals(2, page0.size());
        assertEquals(1, page2.size()); // 5 records: 2 + 2 + 1
        assertEquals(5, historyRepository.count(filter));

        // The newest record (highest id for equal timestamps) comes first.
        assertTrue(page0.get(0).id() > page0.get(1).id());
    }

    @Test
    void historyFiltersByMethodAndStatus() {
        historyRepository.insert(sampleEntry("https://api.example.com/a", 200));
        historyRepository.insert(sampleEntry("https://api.example.com/b", 500));

        var getFilter = new HistoryRepository.HistoryFilter("GET", 500, null);
        List<HistoryEntry> matches = historyRepository.search(getFilter, "executedAt", 0, 10);

        assertEquals(1, matches.size());
        assertEquals(500, matches.get(0).responseStatus());
        assertEquals(1, historyRepository.count(getFilter));
    }

    // ---------------------------------------------------------------
    // collections + saved_requests (cascade)
    // ---------------------------------------------------------------

    @Test
    void collectionCreationAndSavedRequestRetrieval() {
        long collectionId = collectionRepository.insert("My APIs", "demo", "2026-01-01T10:00:00Z");
        RequestCollection collection = collectionRepository.findById(collectionId);
        assertNotNull(collection);
        assertEquals("My APIs", collection.name());

        SavedRequest request = new SavedRequest(
                null, collectionId, "Get users", "GET", "https://api.example.com/users",
                "[]", "[]", "NONE", null, "{}", "[]",
                "2026-01-01T10:00:00Z", "2026-01-01T10:00:00Z");
        savedRequestRepository.insert(request, "2026-01-01T10:00:00Z");

        List<SavedRequest> requests = savedRequestRepository.findByCollectionId(collectionId);
        assertEquals(1, requests.size());
        assertEquals("Get users", requests.get(0).name());
    }

    @Test
    void deletingACollectionDeletesItsSavedRequests() {
        long collectionId = collectionRepository.insert("Temp", null, "2026-01-01T10:00:00Z");
        SavedRequest request = new SavedRequest(
                null, collectionId, "R1", "POST", "https://api.example.com/x",
                "[]", "[]", "JSON", "{}", "{}", "[]",
                "2026-01-01T10:00:00Z", "2026-01-01T10:00:00Z");
        savedRequestRepository.insert(request, "2026-01-01T10:00:00Z");
        assertEquals(1, savedRequestRepository.findByCollectionId(collectionId).size());

        // ON DELETE CASCADE (PRAGMA foreign_keys=ON from Hikari init SQL).
        collectionRepository.delete(collectionId);

        assertNull(collectionRepository.findById(collectionId));
        assertEquals(0, savedRequestRepository.findByCollectionId(collectionId).size());
        // The saved_requests table itself must be empty - no orphan rows.
        Integer orphans = jdbcTemplate.queryForObject(
                "SELECT COUNT(*) FROM saved_requests", Integer.class);
        assertEquals(0, orphans);
    }
}
