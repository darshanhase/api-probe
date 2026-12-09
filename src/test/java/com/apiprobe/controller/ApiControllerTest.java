package com.apiprobe.controller;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.web.servlet.MockMvc;

/**
 * MockMvc tests for representative endpoints and validation failures.
 *
 * The web environment is MOCK (no real Tomcat port is opened), so these
 * tests can run while the development server is running on port 8080.
 *
 * Every error response must follow the {errorCode, message, timestamp}
 * contract from GlobalExceptionHandler.
 */
@SpringBootTest(properties = "spring.datasource.url=jdbc:sqlite:target/apiprobe-test.db")
@AutoConfigureMockMvc
class ApiControllerTest {

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private JdbcTemplate jdbcTemplate;

    @BeforeEach
    void cleanDatabase() {
        jdbcTemplate.update("DELETE FROM saved_requests");
        jdbcTemplate.update("DELETE FROM collections");
        jdbcTemplate.update("DELETE FROM request_history");
        jdbcTemplate.update("DELETE FROM environments");
    }

    // ---------------------------------------------------------------
    // history
    // ---------------------------------------------------------------

    @Test
    void historySearchReturnsEmptyPageByDefault() throws Exception {
        mockMvc.perform(get("/api/history"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.content").isArray())
                .andExpect(jsonPath("$.page").value(0))
                .andExpect(jsonPath("$.totalElements").value(0));
    }

    @Test
    void historySearchRejectsUnsupportedSortField() throws Exception {
        mockMvc.perform(get("/api/history").param("sort", "url; DROP TABLE"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errorCode").value("VALIDATION_ERROR"))
                .andExpect(jsonPath("$.message").exists())
                .andExpect(jsonPath("$.timestamp").exists());
    }

    @Test
    void historySearchRejectsNegativePage() throws Exception {
        mockMvc.perform(get("/api/history").param("page", "-1"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errorCode").value("VALIDATION_ERROR"));
    }

    @Test
    void openingMissingHistoryRecordReturns404Contract() throws Exception {
        mockMvc.perform(get("/api/history/999999"))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.errorCode").value("NOT_FOUND"))
                .andExpect(jsonPath("$.message").exists());
    }

    @Test
    void unknownEndpointReturns404Contract() throws Exception {
        mockMvc.perform(get("/api/does-not-exist"))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.errorCode").value("NOT_FOUND"));
    }

    @Test
    void wrongHttpMethodReturns405Contract() throws Exception {
        mockMvc.perform(delete("/api/requests/execute"))
                .andExpect(status().isMethodNotAllowed())
                .andExpect(jsonPath("$.errorCode").value("METHOD_NOT_ALLOWED"));
    }

    // ---------------------------------------------------------------
    // request execution validation (nothing is sent to any target)
    // ---------------------------------------------------------------

    @Test
    void executeWithoutUrlFailsValidation() throws Exception {
        String payload = """
                {"method":"GET","url":"","bodyType":"NONE"}""";
        mockMvc.perform(post("/api/requests/execute")
                        .contentType(MediaType.APPLICATION_JSON).content(payload))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errorCode").value("VALIDATION_ERROR"))
                .andExpect(jsonPath("$.message").value(org.hamcrest.Matchers.containsString("url")));
    }

    @Test
    void executeWithMalformedJsonReturns400() throws Exception {
        mockMvc.perform(post("/api/requests/execute")
                        .contentType(MediaType.APPLICATION_JSON).content("{not json"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errorCode").value("INVALID_JSON"));
    }

    @Test
    void executeWithUnsupportedSchemeIsRejectedBeforeAnyConnection() throws Exception {
        String payload = """
                {"method":"GET","url":"file:///etc/passwd","bodyType":"NONE"}""";
        mockMvc.perform(post("/api/requests/execute")
                        .contentType(MediaType.APPLICATION_JSON).content(payload))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errorCode").value("INVALID_URL"));
    }

    @Test
    void executeWithInvalidAssertionIsRejectedBeforeAnyConnection() throws Exception {
        String payload = """
                {"method":"GET","url":"http://127.0.0.1:1/x","bodyType":"NONE",
                 "assertions":[{"type":"STATUS_EQUALS","expected":"not-a-number"}]}""";
        mockMvc.perform(post("/api/requests/execute")
                        .contentType(MediaType.APPLICATION_JSON).content(payload))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errorCode").value("INVALID_ASSERTION"));
    }

    // ---------------------------------------------------------------
    // collections
    // ---------------------------------------------------------------

    @Test
    void collectionLifecycleCreateListDelete() throws Exception {
        mockMvc.perform(post("/api/collections")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"name\":\"Weather API\",\"description\":\"demo\"}"))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.id").isNumber())
                .andExpect(jsonPath("$.name").value("Weather API"));

        mockMvc.perform(get("/api/collections"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[0].name").value("Weather API"));

        // Deleting an unknown collection is a 404, not a silent success.
        mockMvc.perform(delete("/api/collections/999999"))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.errorCode").value("NOT_FOUND"));
    }

    @Test
    void collectionWithoutNameFailsValidation() throws Exception {
        mockMvc.perform(post("/api/collections")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"name\":\"\"}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errorCode").value("VALIDATION_ERROR"));
    }

    // ---------------------------------------------------------------
    // environments
    // ---------------------------------------------------------------

    @Test
    void environmentLifecycleCreateListDelete() throws Exception {
        mockMvc.perform(post("/api/environments")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"name\":\"Local\",\"variables\":[]}"))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.name").value("Local"));

        mockMvc.perform(get("/api/environments"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[0].name").value("Local"));

        // The spec has no GET /api/environments/{id}; a PUT on a missing
        // record exercises the same NotFoundException -> 404 contract.
        mockMvc.perform(org.springframework.test.web.servlet.request.MockMvcRequestBuilders
                        .put("/api/environments/999999")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"name\":\"Ghost\",\"variables\":[]}"))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.errorCode").value("NOT_FOUND"));
    }
}
