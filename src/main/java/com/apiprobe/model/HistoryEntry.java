package com.apiprobe.model;

/**
 * Database entity for one row of request_history.
 *
 * A Java record is used here (unlike the mutable DTO classes):
 *   - rows coming out of the database are naturally immutable,
 *   - the compact constructor gives us one obvious way to create an instance,
 *   - accessors are method calls (entry.method()) instead of getters.
 *
 * All JSON-ish columns are stored as String; parsing back to objects happens
 * in HistoryService/HistoryRepository when a record is read.
 *
 * @param id               primary key (null before insertion)
 * @param method           HTTP method, e.g. GET
 * @param url              final URL that was requested
 * @param queryParams      JSON array of key/value rows (or null)
 * @param requestHeaders   JSON array of key/value rows, secrets redacted
 * @param bodyType         NONE / JSON / TEXT / FORM
 * @param requestBody      payload or form rows, only when storePayloads was on
 * @param responseStatus   null when no HTTP response was received
 * @param responseHeaders  JSON object of response headers (Set-Cookie redacted)
 * @param responseBody     only when storePayloads was on
 * @param responseTimeMs   measured with System.nanoTime() over headers+body
 * @param responseSizeBytes actual received bytes (not String.length)
 * @param assertionResults JSON array of assertion outcomes
 * @param errorMessage     network failure description, null on success
 * @param executedAt       UTC ISO-8601 timestamp
 */
public record HistoryEntry(
        Long id,
        String method,
        String url,
        String queryParams,
        String requestHeaders,
        String bodyType,
        String requestBody,
        Integer responseStatus,
        String responseHeaders,
        String responseBody,
        Long responseTimeMs,
        Long responseSizeBytes,
        String assertionResults,
        String errorMessage,
        String executedAt
) {
    /** Creates a copy with a new id (used after insertion to attach the generated key). */
    public HistoryEntry withId(Long newId) {
        return new HistoryEntry(newId, method, url, queryParams, requestHeaders, bodyType,
                requestBody, responseStatus, responseHeaders, responseBody, responseTimeMs,
                responseSizeBytes, assertionResults, errorMessage, executedAt);
    }
}
