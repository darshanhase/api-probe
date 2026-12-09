package com.apiprobe.service;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.io.OutputStream;
import java.net.InetSocketAddress;
import java.net.ServerSocket;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.concurrent.Executors;

import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;

import com.apiprobe.dto.AssertionDto;
import com.apiprobe.dto.ExecuteRequestDto;
import com.apiprobe.dto.ExecuteResponseDto;
import com.apiprobe.dto.KeyValueDto;
import com.apiprobe.model.AssertionType;
import com.apiprobe.model.BodyType;
import com.apiprobe.model.HttpMethod;
import com.sun.net.httpserver.HttpServer;

/**
 * HTTP execution tests against a local mock server built on Java's
 * built-in com.sun.net.httpserver.HttpServer (no internet required).
 *
 * Covered scenarios (prompt.txt section 23):
 *   successful GET, POST body, target returning 404, target returning 500,
 *   timeout, connection failure, oversized response, redirect handling.
 */
@SpringBootTest(properties = "spring.datasource.url=jdbc:sqlite:target/apiprobe-test.db")
class HttpExecutionServiceTest {

    @Autowired
    private HttpExecutionService httpExecutionService;

    private static HttpServer server;
    private static String baseUrl;

    @BeforeAll
    static void startMockServer() throws IOException {
        server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        // Cached pool: a sleeping handler (timeout test) must not block others.
        server.setExecutor(Executors.newCachedThreadPool());

        server.createContext("/ok", exchange -> {
            byte[] body = "{\"name\":\"api-probe\",\"status\":\"up\"}"
                    .getBytes(StandardCharsets.UTF_8);
            exchange.getResponseHeaders().add("Content-Type", "application/json");
            exchange.sendResponseHeaders(200, body.length);
            try (OutputStream out = exchange.getResponseBody()) {
                out.write(body);
            }
        });

        server.createContext("/echo", exchange -> {
            byte[] received = exchange.getRequestBody().readAllBytes();
            exchange.getResponseHeaders().add("Content-Type", "application/json");
            exchange.sendResponseHeaders(200, received.length);
            try (OutputStream out = exchange.getResponseBody()) {
                out.write(received);
            }
        });

        server.createContext("/reflect", exchange -> {
            // Echoes back one received header so tests can verify outgoing headers.
            String headerValue = exchange.getRequestHeaders().getFirst("X-Test-Header");
            byte[] body = String.valueOf(headerValue).getBytes(StandardCharsets.UTF_8);
            exchange.sendResponseHeaders(200, body.length);
            try (OutputStream out = exchange.getResponseBody()) {
                out.write(body);
            }
        });

        server.createContext("/missing", exchange -> {
            byte[] body = "not found".getBytes(StandardCharsets.UTF_8);
            exchange.sendResponseHeaders(404, body.length);
            try (OutputStream out = exchange.getResponseBody()) {
                out.write(body);
            }
        });

        server.createContext("/error", exchange -> {
            byte[] body = "server exploded".getBytes(StandardCharsets.UTF_8);
            exchange.sendResponseHeaders(500, body.length);
            try (OutputStream out = exchange.getResponseBody()) {
                out.write(body);
            }
        });

        server.createContext("/slow", exchange -> {
            try {
                Thread.sleep(3_000); // longer than the test's 500 ms timeout
            } catch (InterruptedException ignored) {
                Thread.currentThread().interrupt();
            }
            byte[] body = "too late".getBytes(StandardCharsets.UTF_8);
            exchange.sendResponseHeaders(200, body.length);
            try (OutputStream out = exchange.getResponseBody()) {
                out.write(body);
            }
        });

        server.createContext("/huge", exchange -> {
            // 6 MB > the 5 MB application limit.
            byte[] body = "x".repeat(6 * 1024 * 1024).getBytes(StandardCharsets.UTF_8);
            exchange.sendResponseHeaders(200, body.length);
            try (OutputStream out = exchange.getResponseBody()) {
                out.write(body);
            }
        });

        server.createContext("/redirect", exchange -> {
            exchange.getResponseHeaders().add("Location", "/ok");
            exchange.sendResponseHeaders(302, -1);
            exchange.close();
        });

        server.start();
        baseUrl = "http://127.0.0.1:" + server.getAddress().getPort();
    }

    @AfterAll
    static void stopMockServer() {
        server.stop(0);
    }

    // ---------------------------------------------------------------
    // helpers
    // ---------------------------------------------------------------

    private ExecuteRequestDto request(HttpMethod method, String path) {
        ExecuteRequestDto dto = new ExecuteRequestDto();
        dto.setMethod(method);
        dto.setUrl(baseUrl + path);
        dto.setBodyType(BodyType.NONE);
        return dto;
    }

    /** A free port: nothing listens there, so connecting must be refused. */
    private static int closedPort() throws IOException {
        try (ServerSocket socket = new ServerSocket(0)) {
            return socket.getLocalPort();
        }
    }

    // ---------------------------------------------------------------
    // tests
    // ---------------------------------------------------------------

    @Test
    void successfulGetReturnsStatusBodyAndPassesAssertions() {
        ExecuteRequestDto dto = request(HttpMethod.GET, "/ok");
        dto.setAssertions(List.of(
                new AssertionDto(AssertionType.STATUS_EQUALS, 200, null),
                new AssertionDto(AssertionType.JSON_FIELD_EQUALS, "api-probe", "name")));

        ExecuteResponseDto response = httpExecutionService.execute(dto);

        assertTrue(response.isResponseReceived());
        assertEquals(200, response.getStatusCode());
        assertTrue(response.getBody().contains("api-probe"));
        assertEquals("application/json", response.getContentType());
        assertEquals(2, response.getTestResults().size());
        assertTrue(response.getTestResults().stream().allMatch(r -> r.isPassed()));
        assertNotNull(response.getHistoryId()); // sanitized history was stored
    }

    @Test
    void postSendsRequestBodyAndReceivesEcho() {
        ExecuteRequestDto dto = request(HttpMethod.POST, "/echo");
        dto.setBodyType(BodyType.JSON);
        dto.setBody("{\"city\":\"Berlin\"}");

        ExecuteResponseDto response = httpExecutionService.execute(dto);

        assertTrue(response.isResponseReceived());
        assertEquals(200, response.getStatusCode());
        assertEquals("{\"city\":\"Berlin\"}", response.getBody());
    }

    @Test
    void customRequestHeaderIsSentToTheTarget() {
        ExecuteRequestDto dto = request(HttpMethod.GET, "/reflect");
        dto.getHeaders().add(new KeyValueDto("X-Test-Header", "probe-value", true));

        ExecuteResponseDto response = httpExecutionService.execute(dto);

        assertTrue(response.isResponseReceived());
        assertEquals(200, response.getStatusCode());
        // The mock server echoes the header value back in its body.
        assertEquals("probe-value", response.getBody());
    }

    @Test
    void targetReturning404IsAReceivedResponseNotAnError() {
        ExecuteResponseDto response = httpExecutionService.execute(
                request(HttpMethod.GET, "/missing"));

        // A 404 from the target API is a valid answer, not an API Probe failure.
        assertTrue(response.isResponseReceived());
        assertEquals(404, response.getStatusCode());
        assertEquals("Not Found", response.getStatusText());
        assertEquals("not found", response.getBody());
    }

    @Test
    void targetReturning500IsAReceivedResponseNotAnError() {
        ExecuteResponseDto response = httpExecutionService.execute(
                request(HttpMethod.GET, "/error"));

        assertTrue(response.isResponseReceived());
        assertEquals(500, response.getStatusCode());
        assertEquals("server exploded", response.getBody());
    }

    @Test
    void timeoutReturnsAFailedExecutionWithExplanation() {
        ExecuteRequestDto dto = request(HttpMethod.GET, "/slow");
        dto.setTimeoutMs(500);

        ExecuteResponseDto response = httpExecutionService.execute(dto);

        assertFalse(response.isResponseReceived());
        assertNotNull(response.getErrorMessage());
        assertTrue(response.getErrorMessage().toLowerCase().contains("timed out"),
                "Expected a timeout message but got: " + response.getErrorMessage());
    }

    @Test
    void connectionFailureReturnsAFailedExecution() throws IOException {
        ExecuteRequestDto dto = request(HttpMethod.GET, "/never");
        dto.setUrl("http://127.0.0.1:" + closedPort() + "/never");

        ExecuteResponseDto response = httpExecutionService.execute(dto);

        assertFalse(response.isResponseReceived());
        assertNotNull(response.getErrorMessage());
        assertTrue(response.getErrorMessage().toLowerCase().contains("refused"),
                "Expected a connection error but got: " + response.getErrorMessage());
    }

    @Test
    void oversizedResponseIsRejectedWhileReadingTheStream() {
        ExecuteResponseDto response = httpExecutionService.execute(
                request(HttpMethod.GET, "/huge"));

        // 6 MB exceeds the 5 MB cap: stopped during streaming, not buffered.
        assertFalse(response.isResponseReceived());
        assertNotNull(response.getErrorMessage());
        assertTrue(response.getErrorMessage().contains("limit"),
                "Expected a size-limit message but got: " + response.getErrorMessage());
    }

    @Test
    void redirectsAreNotFollowed() {
        ExecuteResponseDto response = httpExecutionService.execute(
                request(HttpMethod.GET, "/redirect"));

        // Redirects are disabled: the user sees the real 302 response.
        assertTrue(response.isResponseReceived());
        assertEquals(302, response.getStatusCode());
        assertTrue(response.getHeaders().entrySet().stream()
                .anyMatch(e -> "location".equalsIgnoreCase(e.getKey())
                        && e.getValue().contains("/ok")));
    }
}
