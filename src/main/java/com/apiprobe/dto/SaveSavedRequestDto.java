package com.apiprobe.dto;

import java.util.ArrayList;
import java.util.List;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;

import com.apiprobe.model.BodyType;
import com.apiprobe.model.HttpMethod;

/**
 * Payload for POST /api/collections/{id}/requests and PUT /api/saved-requests/{id}.
 *
 * IMPORTANT: `auth` is saved with secrets stripped (token/password/keyValue
 * are removed unless they are {{placeholders}}). A saved request therefore
 * never stores real credentials.
 */
public class SaveSavedRequestDto {

    @NotBlank(message = "Request name is required")
    private String name;

    @NotNull(message = "HTTP method is required")
    private HttpMethod method;

    private String url = "";

    private List<KeyValueDto> headers = new ArrayList<>();

    private List<KeyValueDto> queryParams = new ArrayList<>();

    @NotNull(message = "Body type is required")
    private BodyType bodyType = BodyType.NONE;

    /** Raw body for JSON/TEXT; ignored for FORM (use formFields). */
    private String body;

    /** Key/value rows for FORM bodies. */
    private List<KeyValueDto> formFields = new ArrayList<>();

    private AuthConfigDto auth = new AuthConfigDto();

    private List<AssertionDto> assertions = new ArrayList<>();

    public String getName() {
        return name;
    }

    public void setName(String name) {
        this.name = name;
    }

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

    public List<AssertionDto> getAssertions() {
        return assertions;
    }

    public void setAssertions(List<AssertionDto> assertions) {
        this.assertions = assertions;
    }
}
