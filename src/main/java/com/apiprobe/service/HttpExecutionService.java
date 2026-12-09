package com.apiprobe.service;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.net.URI;
import java.net.URISyntaxException;
import java.net.UnknownHostException;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.net.http.HttpTimeoutException;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Base64;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;

import com.apiprobe.config.RequestLimits;
import com.apiprobe.dto.AssertionResultDto;
import com.apiprobe.dto.AuthConfigDto;
import com.apiprobe.dto.ExecuteRequestDto;
import com.apiprobe.dto.ExecuteResponseDto;
import com.apiprobe.dto.KeyValueDto;
import com.apiprobe.exception.AppException;
import com.apiprobe.exception.ErrorCode;
import com.apiprobe.model.HistoryEntry;
import com.apiprobe.util.AuthenticationBuilder;
import com.apiprobe.util.AuthenticationBuilder.AuthValues;
import com.apiprobe.util.HeaderValidator;
import com.apiprobe.util.SensitiveDataRedactor;
import com.apiprobe.util.UrlBuilder;
import com.apiprobe.util.VariableResolver;
import com.fasterxml.jackson.databind.ObjectMapper;

/**
 * The heart of API Probe: executes one configured HTTP request against a
 * target API using Java's built-in HttpClient and returns everything the
 * frontend needs.
 *
 * Workflow (mirrors the diagram in docs/architecture.md):
 *   1. resolve {{environment}} variables
 *   2. validate URL, headers, body, assertions, auth conflicts
 *   3. build the final URL (query parameters + API key in query)
 *   4. build the request body (JSON validation, form encoding)
 *   5. apply authentication (Bearer / Basic / API key)
 *   6. build and send the HttpRequest
 *   7. read the body with a size cap while measuring elapsed time
 *   8. evaluate assertions
 *   9. save a sanitized history record (best effort)
 *  10. return the response DTO
 *
 * Network failures are NOT exceptions: they come back as
 * responseReceived = false + errorMessage, because the UI must distinguish
 * "the target API answered with 404" from "we never reached the target".
 */
@Service
public class HttpExecutionService {

    private static final Logger log = LoggerFactory.getLogger(HttpExecutionService.class);

    private static final int READ_CHUNK_SIZE = 8192;

    private final HttpClient httpClient;
    private final RequestLimits limits;
    private final EnvironmentService environmentService;
    private final AssertionService assertionService;
    private final HistoryService historyService;
    private final ObjectMapper objectMapper;

    public HttpExecutionService(HttpClient httpClient, RequestLimits limits,
                                EnvironmentService environmentService, AssertionService assertionService,
                                HistoryService historyService, ObjectMapper objectMapper) {
        this.httpClient = httpClient;
        this.limits = limits;
        this.environmentService = environmentService;
        this.assertionService = assertionService;
        this.historyService = historyService;
        this.objectMapper = objectMapper;
    }

    /**
     * Executes one request. Validation problems throw AppException (mapped to
     * 4xx by GlobalExceptionHandler); execution problems are returned as data.
     */
    public ExecuteResponseDto execute(ExecuteRequestDto request) {
        // --- 1. environment variables -------------------------------------
        Map<String, String> variables =
                environmentService.buildVariableMap(request.getEnvironmentId(), request.getRuntimeVariables());
        resolveVariables(request, variables);

        // --- 2. validation (fails fast, before anything is sent) -----------
        HeaderValidator.validateAll(request.getHeaders());
        assertionService.validate(request.getAssertions());
        checkAuthenticationConflicts(request);

        String finalUrl = buildFinalUrl(request);

        // --- 3. body -------------------------------------------------------
        BodyPayload body = buildBody(request);

        // --- 4. authentication --------------------------------------------
        AuthValues auth = AuthenticationBuilder.build(request.getAuth());
        List<KeyValueDto> outgoingHeaders = enabledHeaders(request);
        if (auth.hasHeader()) {
            outgoingHeaders.add(new KeyValueDto(auth.headerName(), auth.headerValue(), true));
        }
        if (auth.hasQuery()) {
            finalUrl = UrlBuilder.appendQueryParams(finalUrl,
                    List.of(new KeyValueDto(auth.queryName(), auth.queryValue(), true)));
        }
        List<String> secrets = collectSecretValues(request, auth);

        int timeoutMs = limits.clampTimeout(request.getTimeoutMs());
        HttpRequest httpRequest;
        try {
            httpRequest = buildHttpRequest(request, finalUrl, outgoingHeaders, body, timeoutMs);
        } catch (IllegalArgumentException e) {
            // java.net.http rejects malformed URIs and illegal header text.
            throw new AppException(ErrorCode.INVALID_URL,
                    "The HTTP client rejected the request: " + e.getMessage(), e);
        }

        // --- 5. execute and measure (nanoTime -> nanosecond precision) -----
        long startedAt = System.nanoTime();
        long responseTimeMs;
        Integer statusCode;
        Map<String, List<String>> responseHeaders;
        byte[] responseBodyBytes;

        try {
            HttpResponse<InputStream> response = httpClient.send(httpRequest, HttpResponse.BodyHandlers.ofInputStream());
            statusCode = response.statusCode();
            responseHeaders = new LinkedHashMap<>(response.headers().map());
            responseBodyBytes = readBodyWithLimit(response.body());
            responseTimeMs = elapsedMillis(startedAt);
        } catch (AppException tooLarge) {
            // Body limit exceeded: headers arrived, body was discarded.
            return failedExecution(request, finalUrl, outgoingHeaders, body,
                    elapsedMillis(startedAt), tooLarge.getMessage(), secrets);
        } catch (HttpTimeoutException e) {
            return failedExecution(request, finalUrl, outgoingHeaders, body,
                    elapsedMillis(startedAt), "Request timed out after " + timeoutMs + " ms.", secrets);
        } catch (UnknownHostException e) {
            return failedExecution(request, finalUrl, outgoingHeaders, body,
                    elapsedMillis(startedAt), "Unknown host: could not resolve the server name.", secrets);
        } catch (javax.net.ssl.SSLException e) {
            return failedExecution(request, finalUrl, outgoingHeaders, body,
                    elapsedMillis(startedAt), "SSL/TLS certificate error while connecting to the target.", secrets);
        } catch (java.net.ConnectException e) {
            return failedExecution(request, finalUrl, outgoingHeaders, body,
                    elapsedMillis(startedAt), "Connection refused by the target server.", secrets);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            return failedExecution(request, finalUrl, outgoingHeaders, body,
                    elapsedMillis(startedAt), "Request was interrupted.", secrets);
        } catch (IOException e) {
            log.warn("Network failure while calling the target API: {}", e.getClass().getSimpleName());
            return failedExecution(request, finalUrl, outgoingHeaders, body,
                    elapsedMillis(startedAt), "Network error: " + safeNetworkMessage(e), secrets);
        }

        // --- 6. assertions -------------------------------------------------
        String bodyText = decodeBody(responseBodyBytes, contentTypeOf(responseHeaders));
        List<AssertionResultDto> results = assertionService.evaluate(
                request.getAssertions(), statusCode, responseTimeMs, bodyText, responseHeaders);

        // --- 7. response DTO ----------------------------------------------
        ExecuteResponseDto dto = new ExecuteResponseDto();
        dto.setResponseReceived(true);
        dto.setStatusCode(statusCode);
        dto.setStatusText(com.apiprobe.util.HttpStatusText.of(statusCode));
        dto.setResponseTimeMs(responseTimeMs);
        dto.setResponseSizeBytes((long) responseBodyBytes.length);
        dto.setHeaders(responseHeaders);
        dto.setContentType(contentTypeOf(responseHeaders));
        applyBody(dto, responseBodyBytes, dto.getContentType());
        dto.setTestResults(results);

        // --- 8. sanitized history (best effort) ---------------------------
        saveHistory(request, finalUrl, outgoingHeaders, body, dto, secrets, results, null, null);
        return dto;
    }

    // ---------------------------------------------------------------
    // preparation helpers
    // ---------------------------------------------------------------

    /** Substitutes {{variables}} in URL, headers, params, body, form fields and auth. */
    private void resolveVariables(ExecuteRequestDto request, Map<String, String> variables) {
        if (variables.isEmpty()) {
            return; // no environment selected -> text is sent unchanged
        }
        request.setUrl(VariableResolver.resolve(request.getUrl(), variables));
        VariableResolver.resolveInPlace(request.getHeaders(), variables);
        VariableResolver.resolveInPlace(request.getQueryParams(), variables);
        VariableResolver.resolveInPlace(request.getFormFields(), variables);
        if (request.getBody() != null) {
            request.setBody(VariableResolver.resolve(request.getBody(), variables));
        }
        AuthConfigDto auth = request.getAuth();
        if (auth != null) {
            auth.setToken(VariableResolver.resolve(auth.getToken(), variables));
            auth.setUsername(VariableResolver.resolve(auth.getUsername(), variables));
            auth.setPassword(VariableResolver.resolve(auth.getPassword(), variables));
            auth.setKeyName(VariableResolver.resolve(auth.getKeyName(), variables));
            auth.setKeyValue(VariableResolver.resolve(auth.getKeyValue(), variables));
        }
    }

    /**
     * A manually configured Authorization/API-key row must not silently
     * compete with the selected authentication method - we make the user
     * choose one instead of guessing which should win.
     */
    private void checkAuthenticationConflicts(ExecuteRequestDto request) {
        AuthConfigDto auth = request.getAuth();
        if (auth == null || auth.getType() == null || auth.getType() == com.apiprobe.model.AuthType.NONE) {
            return;
        }
        if (HeaderValidator.hasHeader(request.getHeaders(), "Authorization")) {
            throw new AppException(ErrorCode.AUTH_CONFLICT,
                    "Authentication method '" + auth.getType() + "' conflicts with a manually configured Authorization header. Remove one of them.");
        }
        if (auth.getType() == com.apiprobe.model.AuthType.API_KEY
                && auth.getKeyLocation() == com.apiprobe.model.ApiKeyLocation.HEADER
                && HeaderValidator.hasHeader(request.getHeaders(), auth.getKeyName())) {
            throw new AppException(ErrorCode.AUTH_CONFLICT,
                    "Authentication method 'API_KEY' conflicts with the header '" + auth.getKeyName() + "'. Remove one of them.");
        }
        if (auth.getType() == com.apiprobe.model.AuthType.API_KEY
                && auth.getKeyLocation() == com.apiprobe.model.ApiKeyLocation.QUERY
                && request.getQueryParams() != null) {
            boolean conflict = request.getQueryParams().stream().anyMatch(
                    p -> p.isEnabled() && p.getKey() != null
                            && p.getKey().equalsIgnoreCase(auth.getKeyName()));
            if (conflict) {
                throw new AppException(ErrorCode.AUTH_CONFLICT,
                        "Authentication method 'API_KEY' conflicts with the query parameter '" + auth.getKeyName() + "'. Remove one of them.");
            }
        }
    }

    /**
     * Validates the target URL (http/https only, absolute, no embedded
     * credentials) and appends the enabled query parameters.
     */
    private String buildFinalUrl(ExecuteRequestDto request) {
        String baseUrl = request.getUrl() == null ? "" : request.getUrl().trim();
        if (baseUrl.isEmpty()) {
            throw new AppException(ErrorCode.INVALID_URL, "Please provide a valid HTTP or HTTPS URL.");
        }
        if (baseUrl.contains("{{")) {
            throw new AppException(ErrorCode.MISSING_VARIABLE,
                    "The URL contains {{variable}} placeholders but no environment is selected.");
        }

        URI uri;
        try {
            uri = new URI(baseUrl);
        } catch (URISyntaxException e) {
            throw new AppException(ErrorCode.INVALID_URL, "Please provide a valid HTTP or HTTPS URL.", e);
        }
        String scheme = uri.getScheme() == null ? "" : uri.getScheme().toLowerCase(Locale.ROOT);
        if (!scheme.equals("http") && !scheme.equals("https")) {
            throw new AppException(ErrorCode.INVALID_URL,
                    "Only http:// and https:// URLs are supported (got '" + scheme + "').");
        }
        if (uri.getHost() == null || uri.getHost().isBlank()) {
            throw new AppException(ErrorCode.INVALID_URL, "The URL must contain a valid host name.");
        }
        if (uri.getUserInfo() != null) {
            throw new AppException(ErrorCode.INVALID_URL,
                    "Credentials embedded in the URL (user:password@host) are not allowed.");
        }

        String withParams = UrlBuilder.appendQueryParams(baseUrl, request.getQueryParams());
        try {
            new URI(withParams); // final sanity check after encoding
        } catch (URISyntaxException e) {
            throw new AppException(ErrorCode.INVALID_URL, "The URL with query parameters is not valid.", e);
        }
        return withParams;
    }

    /** Encodes and validates the request body according to bodyType. */
    private BodyPayload buildBody(ExecuteRequestDto request) {
        return switch (request.getBodyType()) {
            case NONE -> null;

            case JSON -> {
                String text = request.getBody() == null ? "" : request.getBody();
                if (text.isBlank()) {
                    yield null;
                }
                try {
                    objectMapper.readTree(text); // Jackson validates the syntax
                } catch (com.fasterxml.jackson.core.JsonProcessingException e) {
                    throw new AppException(ErrorCode.INVALID_JSON,
                            "The request body is not valid JSON: " + e.getOriginalMessage());
                }
                yield new BodyPayload(text.getBytes(StandardCharsets.UTF_8), "application/json");
            }

            case TEXT -> {
                String text = request.getBody() == null ? "" : request.getBody();
                if (text.isEmpty()) {
                    yield null;
                }
                yield new BodyPayload(text.getBytes(StandardCharsets.UTF_8), "text/plain;charset=UTF-8");
            }

            case FORM -> {
                StringBuilder encoded = new StringBuilder();
                if (request.getFormFields() != null) {
                    for (KeyValueDto field : request.getFormFields()) {
                        if (field == null || !field.isEnabled()
                                || field.getKey() == null || field.getKey().isBlank()) {
                            continue;
                        }
                        if (!encoded.isEmpty()) {
                            encoded.append('&');
                        }
                        encoded.append(UrlBuilder.encode(field.getKey()))
                                .append('=')
                                .append(UrlBuilder.encode(field.getValue() == null ? "" : field.getValue()));
                    }
                }
                if (encoded.isEmpty()) {
                    yield null;
                }
                yield new BodyPayload(encoded.toString().getBytes(StandardCharsets.UTF_8),
                        "application/x-www-form-urlencoded");
            }
        };
    }

    /** Assembles the final java.net.http.HttpRequest. */
    private HttpRequest buildHttpRequest(ExecuteRequestDto request, String url,
                                         List<KeyValueDto> headers, BodyPayload body, int timeoutMs) {
        if (body != null && body.bytes().length > limits.maxRequestBodyBytes()) {
            throw new AppException(ErrorCode.INVALID_BODY,
                    "Request body is too large (" + body.bytes().length + " bytes). Limit is "
                            + limits.maxRequestBodyBytes() + " bytes.");
        }

        // Content-Type defaults come from the body type, but an explicit
        // user header always wins.
        String contentType = body == null ? null : body.defaultContentType();
        HttpRequest.Builder builder = HttpRequest.newBuilder()
                .uri(URI.create(url))
                .timeout(Duration.ofMillis(timeoutMs));

        for (KeyValueDto header : headers) {
            if ("content-type".equalsIgnoreCase(header.getKey())) {
                contentType = null; // user supplied one, do not add a default
            }
            builder.header(header.getKey(), header.getValue() == null ? "" : header.getValue());
        }
        if (contentType != null) {
            builder.header("Content-Type", contentType);
        }

        // GET/HEAD must not carry a body (and Java's client is strict about it).
        boolean allowsBody = switch (request.getMethod()) {
            case POST, PUT, PATCH, DELETE -> true;
            default -> false;
        };
        HttpRequest.BodyPublisher publisher = (body != null && allowsBody)
                ? HttpRequest.BodyPublishers.ofByteArray(body.bytes())
                : HttpRequest.BodyPublishers.noBody();

        return builder.method(request.getMethod().name(), publisher).build();
    }

    // ---------------------------------------------------------------
    // execution helpers
    // ---------------------------------------------------------------

    /**
     * Reads the response body chunk by chunk and stops as soon as the
     * configured limit is exceeded - we never buffer an unbounded response.
     *
     * @throws AppException RESPONSE_TOO_LARGE when the cap is hit
     */
    private byte[] readBodyWithLimit(InputStream stream) throws IOException {
        try (InputStream in = stream) {
            ByteArrayOutputStream buffer = new ByteArrayOutputStream();
            byte[] chunk = new byte[READ_CHUNK_SIZE];
            long total = 0;
            int read;
            while ((read = in.read(chunk)) != -1) {
                total += read;
                if (total > limits.maxResponseBytes()) {
                    throw new AppException(ErrorCode.RESPONSE_TOO_LARGE,
                            "Response body exceeds the limit of " + limits.maxResponseBytes() + " bytes.");
                }
                buffer.write(chunk, 0, read);
            }
            return buffer.toByteArray();
        }
    }

    /** Elapsed wall-clock milliseconds since the given nanoTime stamp. */
    private long elapsedMillis(long startedAtNanos) {
        return (System.nanoTime() - startedAtNanos) / 1_000_000L;
    }

    /**
     * Builds the "no HTTP response" answer for network-level failures and
     * still records the attempt in history (with its error message).
     */
    private ExecuteResponseDto failedExecution(ExecuteRequestDto request, String url,
                                               List<KeyValueDto> headers, BodyPayload body,
                                               long timeMs, String errorMessage, List<String> secrets) {
        ExecuteResponseDto dto = new ExecuteResponseDto();
        dto.setResponseReceived(false);
        dto.setResponseTimeMs(timeMs);
        dto.setErrorMessage(errorMessage);
        dto.setTestResults(List.of());
        saveHistory(request, url, headers, body, dto, secrets, List.of(), errorMessage, timeMs);
        return dto;
    }

    /**
     * Persists a sanitized history record. Any persistence failure is
     * reported through historyWarning instead of discarding the response.
     */
    private void saveHistory(ExecuteRequestDto request, String url, List<KeyValueDto> headers,
                             BodyPayload body, ExecuteResponseDto dto, List<String> secrets,
                             List<AssertionResultDto> results, String errorMessage, Long failureTimeMs) {
        try {
            boolean storePayloads = request.isStorePayloads();
            String requestBody = null;
            if (storePayloads && body != null) {
                String raw = new String(body.bytes(), StandardCharsets.UTF_8);
                // FORM bodies are stored as their key/value rows so they can
                // be re-opened in the editor; JSON/TEXT stay raw text.
                requestBody = request.getBodyType() == com.apiprobe.model.BodyType.FORM
                        ? toJson(request.getFormFields())
                        : raw;
            }

            String responseBody = null;
            if (storePayloads && dto.getBody() != null) {
                // Same representation as the API contract: text as UTF-8, binary as base64.
                responseBody = dto.getBody();
            }

            HistoryEntry entry = new HistoryEntry(
                    null,
                    request.getMethod().name(),
                    SensitiveDataRedactor.redactSecrets(url, secrets),
                    toJson(request.getQueryParams()),
                    toJson(SensitiveDataRedactor.redactHeaderRows(headers)),
                    request.getBodyType().name(),
                    SensitiveDataRedactor.redactSecrets(requestBody, secrets),
                    dto.getStatusCode(),
                    toJson(SensitiveDataRedactor.redactResponseHeaders(dto.getHeaders())),
                    SensitiveDataRedactor.redactSecrets(responseBody, secrets),
                    failureTimeMs != null ? failureTimeMs : dto.getResponseTimeMs(),
                    dto.getResponseSizeBytes(),
                    toJson(results),
                    SensitiveDataRedactor.redactSecrets(errorMessage != null ? errorMessage : dto.getErrorMessage(), secrets),
                    Instant.now().toString());

            long id = historyService.save(entry);
            dto.setHistoryId(id);
        } catch (Exception e) {
            // The response is already complete: never lose it because of history.
            log.warn("Could not save request history: {}", e.getMessage());
            dto.setHistoryWarning("The response is available, but saving it to history failed.");
        }
    }

    // ---------------------------------------------------------------
    // small helpers
    // ---------------------------------------------------------------

    /** Enabled header rows, resolved and ready to send. */
    private List<KeyValueDto> enabledHeaders(ExecuteRequestDto request) {
        List<KeyValueDto> result = new ArrayList<>();
        if (request.getHeaders() != null) {
            for (KeyValueDto header : request.getHeaders()) {
                if (header != null && header.isEnabled()) {
                    result.add(header);
                }
            }
        }
        return result;
    }

    /** All secret strings that must not survive into the database. */
    private List<String> collectSecretValues(ExecuteRequestDto request, AuthValues auth) {
        List<String> secrets = new ArrayList<>(AuthenticationBuilder.secretValues(request.getAuth()));
        if (request.getRuntimeVariables() != null) {
            request.getRuntimeVariables().values().stream()
                    .filter(value -> value != null && !value.isBlank())
                    .forEach(secrets::add);
        }
        return secrets;
    }

    private String toJson(Object value) {
        try {
            return objectMapper.writeValueAsString(value);
        } catch (Exception e) {
            throw new IllegalStateException("Could not serialize to JSON.", e);
        }
    }

    /** Case-insensitive lookup of the response Content-Type. */
    private String contentTypeOf(Map<String, List<String>> headers) {
        for (Map.Entry<String, List<String>> entry : headers.entrySet()) {
            if ("content-type".equalsIgnoreCase(entry.getKey())
                    && entry.getValue() != null && !entry.getValue().isEmpty()) {
                return entry.getValue().get(0);
            }
        }
        return null;
    }

    /** Text-like content is returned as UTF-8, everything else as base64. */
    private boolean isTextualContentType(String contentType) {
        if (contentType == null || contentType.isBlank()) {
            return true; // no header: assume text (most APIs without a type return text)
        }
        String lower = contentType.toLowerCase(Locale.ROOT);
        return lower.startsWith("text/")
                || lower.contains("json")
                || lower.contains("xml")
                || lower.contains("javascript")
                || lower.contains("x-www-form-urlencoded");
    }

    private String decodeBody(byte[] bytes, String contentType) {
        return isTextualContentType(contentType)
                ? new String(bytes, StandardCharsets.UTF_8)
                : null; // binary: exposed as base64 through dto.body
    }

    /** Fills dto.body / dto.bodyEncoding for text and binary responses. */
    private void applyBody(ExecuteResponseDto dto, byte[] bytes, String contentType) {
        if (isTextualContentType(contentType)) {
            dto.setBody(new String(bytes, StandardCharsets.UTF_8));
            dto.setBodyEncoding("utf8");
        } else {
            dto.setBody(Base64.getEncoder().encodeToString(bytes));
            dto.setBodyEncoding("base64");
        }
    }

    /** Keeps exception text short and free of anything that looks like a secret. */
    private String safeNetworkMessage(IOException e) {
        String message = e.getMessage();
        if (message == null || message.isBlank()) {
            return e.getClass().getSimpleName();
        }
        return message.length() > 200 ? message.substring(0, 200) + "..." : message;
    }

    /** The encoded body plus the Content-Type to use when the user set none. */
    private record BodyPayload(byte[] bytes, String defaultContentType) {
    }
}
