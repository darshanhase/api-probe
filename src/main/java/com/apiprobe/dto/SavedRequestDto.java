package com.apiprobe.dto;

import java.util.ArrayList;
import java.util.List;

import com.apiprobe.model.BodyType;
import com.apiprobe.model.HttpMethod;

/**
 * Saved request returned to the frontend (GET /api/saved-requests/{id} and
 * the list under a collection). Structure mirrors SaveSavedRequestDto so the
 * response can be loaded straight back into the request builder.
 */
public class SavedRequestDto {

    private Long id;
    private Long collectionId;
    private String name;
    private HttpMethod method;
    private String url;
    private List<KeyValueDto> headers = new ArrayList<>();
    private List<KeyValueDto> queryParams = new ArrayList<>();
    private BodyType bodyType = BodyType.NONE;
    private String requestBody;
    private List<KeyValueDto> formFields = new ArrayList<>();
    private AuthConfigDto auth = new AuthConfigDto();
    private List<AssertionDto> assertions = new ArrayList<>();
    private String createdAt;
    private String updatedAt;

    public Long getId() {
        return id;
    }

    public void setId(Long id) {
        this.id = id;
    }

    public Long getCollectionId() {
        return collectionId;
    }

    public void setCollectionId(Long collectionId) {
        this.collectionId = collectionId;
    }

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

    public String getCreatedAt() {
        return createdAt;
    }

    public void setCreatedAt(String createdAt) {
        this.createdAt = createdAt;
    }

    public String getUpdatedAt() {
        return updatedAt;
    }

    public void setUpdatedAt(String updatedAt) {
        this.updatedAt = updatedAt;
    }
}
