package com.apiprobe.dto;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

import com.apiprobe.model.AuthType;
import com.apiprobe.model.BodyType;
import com.apiprobe.model.HttpMethod;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;

/**
 * Complete request configuration sent by the browser to POST /api/requests/execute.
 *
 * The frontend sends everything in one JSON body; the backend then performs
 * the actual HTTP call. The browser never calls the target API directly
 * (that would run into CORS restrictions and hide backend behaviour).
 */
public class ExecuteRequestDto {

    @NotNull(message = "HTTP method is required")
    private HttpMethod method;

    @NotBlank(message = "URL is required")
    private String url;

    private List<KeyValueDto> headers = new ArrayList<>();

    private List<KeyValueDto> queryParams = new ArrayList<>();

    @NotNull(message = "Body type is required")
    private BodyType bodyType = BodyType.NONE;

    /** Raw body text for JSON and TEXT body types. */
    private String body;

    /** Key/value rows used when bodyType = FORM. */
    private List<KeyValueDto> formFields = new ArrayList<>();

    private AuthConfigDto auth = new AuthConfigDto();

    /** Selected environment for {{variable}} substitution; null = none. */
    private Long environmentId;

    /**
     * Secret variable values supplied at execution time. They exist only in
     * memory for the duration of the call and are never persisted anywhere.
     */
    private Map<String, String> runtimeVariables = Map.of();

    /** Requested timeout in ms; clamped to app.request.max-timeout-ms. */
    private Integer timeoutMs;

    /** Off by default: request/response bodies are only stored when enabled. */
    private boolean storePayloads;

    private List<AssertionDto> assertions = new ArrayList<>();

    public HttpMethod getMethod() {
        return method;
    }

    public void setMethod(HttpMethod method) {
        this.method = method;
    }

    public String getUrl() {
        return url;
    }

    public void setUrl(String url) {
        this.url = url;
    }

    public List<KeyValueDto> getHeaders() {
        return headers;
    }

    public void setHeaders(List<KeyValueDto> headers) {
        this.headers = headers;
    }

    public List<KeyValueDto> getQueryParams() {
        return queryParams;
    }

    public void setQueryParams(List<KeyValueDto> queryParams) {
        this.queryParams = queryParams;
    }

    public BodyType getBodyType() {
        return bodyType;
    }

    public void setBodyType(BodyType bodyType) {
        this.bodyType = bodyType;
    }

    public String getBody() {
        return body;
    }

    public void setBody(String body) {
        this.body = body;
    }

    public List<KeyValueDto> getFormFields() {
        return formFields;
    }

    public void setFormFields(List<KeyValueDto> formFields) {
        this.formFields = formFields;
    }

    public AuthConfigDto getAuth() {
        return auth;
    }

    public void setAuth(AuthConfigDto auth) {
        this.auth = auth;
    }

    public Long getEnvironmentId() {
        return environmentId;
    }

    public void setEnvironmentId(Long environmentId) {
        this.environmentId = environmentId;
    }

    public Map<String, String> getRuntimeVariables() {
        return runtimeVariables;
    }

    public void setRuntimeVariables(Map<String, String> runtimeVariables) {
        this.runtimeVariables = runtimeVariables;
    }

    public Integer getTimeoutMs() {
        return timeoutMs;
    }

    public void setTimeoutMs(Integer timeoutMs) {
        this.timeoutMs = timeoutMs;
    }

    public boolean isStorePayloads() {
        return storePayloads;
    }

    public void setStorePayloads(boolean storePayloads) {
        this.storePayloads = storePayloads;
    }

    public List<AssertionDto> getAssertions() {
        return assertions;
    }

    public void setAssertions(List<AssertionDto> assertions) {
        this.assertions = assertions;
    }

    /** True when the user configured any authentication method. */
    public boolean hasAuthentication() {
        return auth != null && auth.getType() != null && auth.getType() != AuthType.NONE;
    }
}
