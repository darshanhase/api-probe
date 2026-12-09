package com.apiprobe.security;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;

/**
 * Tests for the Host/Origin guard (prompt.txt section 20).
 *
 * MockMvc lets us fake the Host and Origin headers a browser would send,
 * so both rejection paths and the normal local path are covered without
 * any real network traffic.
 */
@SpringBootTest(properties = "spring.datasource.url=jdbc:sqlite:target/apiprobe-test.db")
@AutoConfigureMockMvc
class LocalhostGuardFilterTest {

    @Autowired
    private MockMvc mockMvc;

    @Test
    void rebindingHostHeaderIsRejectedWith403Contract() throws Exception {
        mockMvc.perform(get("/api/history").header("Host", "evil.example.com"))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.errorCode").value("FORBIDDEN"))
                .andExpect(jsonPath("$.message").exists())
                .andExpect(jsonPath("$.timestamp").exists());
    }

    @Test
    void foreignOriginIsRejectedWith403Contract() throws Exception {
        mockMvc.perform(post("/api/collections")
                        .header("Origin", "http://evil.example.com")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"name\":\"x\"}"))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.errorCode").value("FORBIDDEN"));
    }

    @Test
    void sandboxedNullOriginIsRejected() throws Exception {
        mockMvc.perform(get("/api/history").header("Origin", "null"))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.errorCode").value("FORBIDDEN"));
    }

    @Test
    void localhostHostAndOriginAreAccepted() throws Exception {
        mockMvc.perform(get("/api/history")
                        .header("Host", "localhost:8080")
                        .header("Origin", "http://localhost:8080"))
                .andExpect(status().isOk());

        mockMvc.perform(get("/api/history")
                        .header("Host", "127.0.0.1:8080")
                        .header("Origin", "http://127.0.0.1:8080"))
                .andExpect(status().isOk());
    }

    @Test
    void requestWithoutOriginHeaderIsAccepted() throws Exception {
        // curl and the benchmark script send no Origin header at all.
        mockMvc.perform(get("/api/history"))
                .andExpect(status().isOk());
    }
}
