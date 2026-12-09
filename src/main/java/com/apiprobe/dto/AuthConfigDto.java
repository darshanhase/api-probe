package com.apiprobe.dto;

import com.apiprobe.model.ApiKeyLocation;
import com.apiprobe.model.AuthType;

/**
 * Authentication configuration for the outgoing request.
 *
 * Security rule: the secret fields (token, password, keyValue) are used ONLY
 * while the request executes. They are never written to SQLite, never logged
 * and never returned to the browser in any response.
 *
 * When a request is SAVED to a collection, only this DTO's structure is
 * persisted with secrets stripped, so the user can re-enter them later.
 */
public class AuthConfigDto {

    /** Defaults to NONE so clients may omit the whole object. */
    private AuthType type = AuthType.NONE;

    private String token;                 // used by BEARER
    private String username;              // used by BASIC
    private String password;              // used by BASIC
    private String keyName;               // used by API_KEY
    private String keyValue;              // used by API_KEY
    private ApiKeyLocation keyLocation = ApiKeyLocation.HEADER; // used by API_KEY

    public AuthConfigDto() {
    }

    public AuthType getType() {
        return type;
    }

    public void setType(AuthType type) {
        this.type = type;
    }

    public String getToken() {
        return token;
    }

    public void setToken(String token) {
        this.token = token;
    }

    public String getUsername() {
        return username;
    }

    public void setUsername(String username) {
        this.username = username;
    }

    public String getPassword() {
        return password;
    }

    public void setPassword(String password) {
        this.password = password;
    }

    public String getKeyName() {
        return keyName;
    }

    public void setKeyName(String keyName) {
        this.keyName = keyName;
    }

    public String getKeyValue() {
        return keyValue;
    }

    public void setKeyValue(String keyValue) {
        this.keyValue = keyValue;
    }

    public ApiKeyLocation getKeyLocation() {
        return keyLocation;
    }

    public void setKeyLocation(ApiKeyLocation keyLocation) {
        this.keyLocation = keyLocation;
    }
}
