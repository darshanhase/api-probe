package com.apiprobe.dto;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

/**
 * Full history record, parsed back into structured objects so the frontend
 * can re-populate the request builder ("Open" button) and show the response.
 *
 * Note on authentication: history NEVER stores auth configuration or secret
 * values. Opening a historical request leaves the Auth tab at "No auth" -
 * credentials must be re-entered before re-executing.
 */
public class HistoryDetailDto {

    private Long id;
    private String method;
    private String url;
    private List<KeyValueDto> queryParams = new ArrayList<>();
    private List<KeyValueDto> headers = new ArrayList<>();
    private String bodyType;

    /** Raw text body for JSON/TEXT (null when payload storage was off). */
    private String requestBody;

    /** Parsed rows when bodyType = FORM. */
    private List<KeyValueDto> formFields = new ArrayList<>();

    private Integer statusCode;
    private String statusText;
    private Long responseTimeMs;
    private Long responseSizeBytes;
    private Map<String, List<String>> responseHeaders = Map.of();

    /** Response body (null when payload storage was off). */
    private String responseBody;

    private List<AssertionResultDto> assertionResults = new ArrayList<>();
    private String errorMessage;
    private String executedAt;

    /** True when request/response payloads were stored for this execution. */
    private boolean payloadsStored;

    public Long getId() {
        return id;
    }

    public void setId(Long id) {
        this.id = id;
    }

    public String getMethod() {
        return method;
    }

    public void setMethod(String method) {
        this.method = method;
    }

    public String getUrl() {
        return url;
    }

    public void setUrl(String url) {
        this.url = url;
    }

    public List<KeyValueDto> getQueryParams() {
        return queryParams;
    }

    public void setQueryParams(List<KeyValueDto> queryParams) {
        this.queryParams = queryParams;
    }

    public List<KeyValueDto> getHeaders() {
        return headers;
    }

    public void setHeaders(List<KeyValueDto> headers) {
        this.headers = headers;
    }

    public String getBodyType() {
        return bodyType;
    }

    public void setBodyType(String bodyType) {
        this.bodyType = bodyType;
    }

    public String getRequestBody() {
        return requestBody;
    }

    public void setRequestBody(String requestBody) {
        this.requestBody = requestBody;
    }

    public List<KeyValueDto> getFormFields() {
        return formFields;
    }

    public void setFormFields(List<KeyValueDto> formFields) {
        this.formFields = formFields;
    }

    public Integer getStatusCode() {
        return statusCode;
    }

    public void setStatusCode(Integer statusCode) {
        this.statusCode = statusCode;
    }

    public String getStatusText() {
        return statusText;
    }

    public void setStatusText(String statusText) {
        this.statusText = statusText;
    }

    public Long getResponseTimeMs() {
        return responseTimeMs;
    }

    public void setResponseTimeMs(Long responseTimeMs) {
        this.responseTimeMs = responseTimeMs;
    }

    public Long getResponseSizeBytes() {
        return responseSizeBytes;
    }

    public void setResponseSizeBytes(Long responseSizeBytes) {
        this.responseSizeBytes = responseSizeBytes;
    }

    public Map<String, List<String>> getResponseHeaders() {
        return responseHeaders;
    }

    public void setResponseHeaders(Map<String, List<String>> responseHeaders) {
        this.responseHeaders = responseHeaders;
    }

    public String getResponseBody() {
        return responseBody;
    }

    public void setResponseBody(String responseBody) {
        this.responseBody = responseBody;
    }

    public List<AssertionResultDto> getAssertionResults() {
        return assertionResults;
    }

    public void setAssertionResults(List<AssertionResultDto> assertionResults) {
        this.assertionResults = assertionResults;
    }

    public String getErrorMessage() {
        return errorMessage;
    }

    public void setErrorMessage(String errorMessage) {
        this.errorMessage = errorMessage;
    }

    public String getExecutedAt() {
        return executedAt;
    }

    public void setExecutedAt(String executedAt) {
        this.executedAt = executedAt;
    }

    public boolean isPayloadsStored() {
        return payloadsStored;
    }

    public void setPayloadsStored(boolean payloadsStored) {
        this.payloadsStored = payloadsStored;
    }
}
