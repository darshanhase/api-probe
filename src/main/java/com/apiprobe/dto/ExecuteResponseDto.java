package com.apiprobe.dto;

import java.util.List;
import java.util.Map;

/**
 * Everything the frontend needs to render the response workspace.
 *
 * Two important flags:
 *   - responseReceived=true  -> we got a real HTTP response from the target
 *     API (even 400/401/404/500 counts as "received" - it is NOT an API Probe error).
 *   - responseReceived=false -> network-level failure (timeout, refused,
 *     unknown host, TLS error). `errorMessage` explains what happened.
 *
 * `historyWarning` is set when the response arrived but saving it to SQLite
 * failed: the response itself is still returned to the user.
 */
public class ExecuteResponseDto {

    private boolean responseReceived;

    private Integer statusCode;

    /** Reason phrase, e.g. "Not Found" (null when no response was received). */
    private String statusText;

    private Long responseTimeMs;

    private Long responseSizeBytes;

    /** Response headers; multi-valued headers keep a list of values. */
    private Map<String, List<String>> headers = Map.of();

    /**
     * Response body. Encoding is utf8 for textual content and base64 for
     * binary content so the browser can download it without corruption.
     */
    private String body;

    private String bodyEncoding = "utf8";

    /** Content-Type of the response, used by the UI to pick pretty/raw views. */
    private String contentType;

    private List<AssertionResultDto> testResults = List.of();

    /** Primary key of the created request_history row, if it was saved. */
    private Long historyId;

    /** Set when responseReceived = false. */
    private String errorMessage;

    /** Set when the response was received but history persistence failed. */
    private String historyWarning;

    public boolean isResponseReceived() {
        return responseReceived;
    }

    public void setResponseReceived(boolean responseReceived) {
        this.responseReceived = responseReceived;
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

    public Map<String, List<String>> getHeaders() {
        return headers;
    }

    public void setHeaders(Map<String, List<String>> headers) {
        this.headers = headers;
    }

    public String getBody() {
        return body;
    }

    public void setBody(String body) {
        this.body = body;
    }

    public String getBodyEncoding() {
        return bodyEncoding;
    }

    public void setBodyEncoding(String bodyEncoding) {
        this.bodyEncoding = bodyEncoding;
    }

    public String getContentType() {
        return contentType;
    }

    public void setContentType(String contentType) {
        this.contentType = contentType;
    }

    public List<AssertionResultDto> getTestResults() {
        return testResults;
    }

    public void setTestResults(List<AssertionResultDto> testResults) {
        this.testResults = testResults;
    }

    public Long getHistoryId() {
        return historyId;
    }

    public void setHistoryId(Long historyId) {
        this.historyId = historyId;
    }

    public String getErrorMessage() {
        return errorMessage;
    }

    public void setErrorMessage(String errorMessage) {
        this.errorMessage = errorMessage;
    }

    public String getHistoryWarning() {
        return historyWarning;
    }

    public void setHistoryWarning(String historyWarning) {
        this.historyWarning = historyWarning;
    }
}
