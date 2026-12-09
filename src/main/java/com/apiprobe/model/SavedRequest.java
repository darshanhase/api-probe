package com.apiprobe.model;

/**
 * Database entity for one row of saved_requests.
 *
 * JSON columns hold arrays/objects serialized with Jackson:
 *   headers / query_params -> [{key, value, enabled}, ...]
 *   auth_config            -> auth settings WITHOUT secret values
 *   assertions             -> [{type, expected, field}, ...]
 *   request_body           -> raw text, or form rows when body_type = FORM
 */
public record SavedRequest(
        Long id,
        Long collectionId,
        String name,
        String method,
        String url,
        String headers,
        String queryParams,
        String bodyType,
        String requestBody,
        String authConfig,
        String assertions,
        String createdAt,
        String updatedAt
) {
}
