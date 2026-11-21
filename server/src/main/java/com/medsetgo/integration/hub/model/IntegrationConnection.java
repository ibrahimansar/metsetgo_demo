package com.medsetgo.integration.hub.model;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

import java.time.Instant;
import java.util.UUID;

/**
 * One customer system we talk to: where it is and how to authenticate.
 * Secrets are stored encrypted ({@code *Enc} columns) and never returned to the client.
 */
@Entity
@Table(name = "integration_connection")
public class IntegrationConnection {

    @Id
    private String id = UUID.randomUUID().toString();

    @Column(nullable = false)
    private String tenantId;

    private String name;

    @Enumerated(EnumType.STRING)
    private SystemType systemType = SystemType.REST;

    @Column(length = 1000)
    private String description;

    private String baseUrl;

    private boolean enabled = true;

    private int timeoutMs = 15000;

    /** JSON object of headers sent on every call, e.g. {"sap-client":"100"}. */
    @Column(length = 4000)
    private String defaultHeadersJson;

    /** JSON object of query parameters sent on every call, e.g. {"$format":"json"}. */
    @Column(length = 4000)
    private String defaultQueryJson;

    /** SAP Gateway: fetch an x-csrf-token (and its session cookies) before any modifying call. */
    private boolean csrfFetch;

    private String csrfFetchPath;

    // ------------------------------------------------------------------ auth

    @Enumerated(EnumType.STRING)
    private AuthType authType = AuthType.NONE;

    /** BASIC username, or the resource owner for the OAuth password grant. */
    private String username;
    @Column(length = 2000)
    private String passwordEnc;

    private String apiKeyName;
    /** HEADER or QUERY. */
    private String apiKeyLocation = "HEADER";
    @Column(length = 2000)
    private String apiKeyValueEnc;

    @Column(length = 4000)
    private String bearerTokenEnc;

    // ----------------------------------------------------------------- oauth

    private String tokenUrl;
    private String authorizeUrl;
    private String clientId;
    @Column(length = 2000)
    private String clientSecretEnc;
    @Column(length = 1000)
    private String scope;
    private String audience;
    /** BASIC (client_id:secret in the Authorization header) or BODY (as form fields). */
    private String clientAuthMethod = "BODY";
    /** JSON object of extra token request parameters, e.g. {"resource":"..."}. */
    @Column(length = 2000)
    private String extraTokenParamsJson;
    private String redirectUri;

    @Column(length = 8000)
    private String accessTokenEnc;
    @Column(length = 8000)
    private String refreshTokenEnc;
    private Instant tokenExpiresAt;
    private Instant tokenObtainedAt;

    // ---------------------------------------------------------------- status

    private Instant lastTestAt;
    private Boolean lastTestOk;
    @Column(length = 2000)
    private String lastTestMessage;

    private Instant createdAt = Instant.now();
    private Instant updatedAt = Instant.now();

    public IntegrationConnection() {
    }

    public IntegrationConnection(String tenantId, String name) {
        this.tenantId = tenantId;
        this.name = name;
    }

    public void touch() { this.updatedAt = Instant.now(); }

    public void clearToken() {
        this.accessTokenEnc = null;
        this.refreshTokenEnc = null;
        this.tokenExpiresAt = null;
        this.tokenObtainedAt = null;
    }

    public String getId() { return id; }
    public String getTenantId() { return tenantId; }
    public String getName() { return name; }
    public void setName(String name) { this.name = name; }
    public SystemType getSystemType() { return systemType; }
    public void setSystemType(SystemType systemType) { this.systemType = systemType; }
    public String getDescription() { return description; }
    public void setDescription(String description) { this.description = description; }
    public String getBaseUrl() { return baseUrl; }
    public void setBaseUrl(String baseUrl) { this.baseUrl = baseUrl; }
    public boolean isEnabled() { return enabled; }
    public void setEnabled(boolean enabled) { this.enabled = enabled; }
    public int getTimeoutMs() { return timeoutMs; }
    public void setTimeoutMs(int timeoutMs) { this.timeoutMs = timeoutMs; }
    public String getDefaultHeadersJson() { return defaultHeadersJson; }
    public void setDefaultHeadersJson(String defaultHeadersJson) { this.defaultHeadersJson = defaultHeadersJson; }
    public String getDefaultQueryJson() { return defaultQueryJson; }
    public void setDefaultQueryJson(String defaultQueryJson) { this.defaultQueryJson = defaultQueryJson; }
    public boolean isCsrfFetch() { return csrfFetch; }
    public void setCsrfFetch(boolean csrfFetch) { this.csrfFetch = csrfFetch; }
    public String getCsrfFetchPath() { return csrfFetchPath; }
    public void setCsrfFetchPath(String csrfFetchPath) { this.csrfFetchPath = csrfFetchPath; }
    public AuthType getAuthType() { return authType; }
    public void setAuthType(AuthType authType) { this.authType = authType; }
    public String getUsername() { return username; }
    public void setUsername(String username) { this.username = username; }
    public String getPasswordEnc() { return passwordEnc; }
    public void setPasswordEnc(String passwordEnc) { this.passwordEnc = passwordEnc; }
    public String getApiKeyName() { return apiKeyName; }
    public void setApiKeyName(String apiKeyName) { this.apiKeyName = apiKeyName; }
    public String getApiKeyLocation() { return apiKeyLocation; }
    public void setApiKeyLocation(String apiKeyLocation) { this.apiKeyLocation = apiKeyLocation; }
    public String getApiKeyValueEnc() { return apiKeyValueEnc; }
    public void setApiKeyValueEnc(String apiKeyValueEnc) { this.apiKeyValueEnc = apiKeyValueEnc; }
    public String getBearerTokenEnc() { return bearerTokenEnc; }
    public void setBearerTokenEnc(String bearerTokenEnc) { this.bearerTokenEnc = bearerTokenEnc; }
    public String getTokenUrl() { return tokenUrl; }
    public void setTokenUrl(String tokenUrl) { this.tokenUrl = tokenUrl; }
    public String getAuthorizeUrl() { return authorizeUrl; }
    public void setAuthorizeUrl(String authorizeUrl) { this.authorizeUrl = authorizeUrl; }
    public String getClientId() { return clientId; }
    public void setClientId(String clientId) { this.clientId = clientId; }
    public String getClientSecretEnc() { return clientSecretEnc; }
    public void setClientSecretEnc(String clientSecretEnc) { this.clientSecretEnc = clientSecretEnc; }
    public String getScope() { return scope; }
    public void setScope(String scope) { this.scope = scope; }
    public String getAudience() { return audience; }
    public void setAudience(String audience) { this.audience = audience; }
    public String getClientAuthMethod() { return clientAuthMethod; }
    public void setClientAuthMethod(String clientAuthMethod) { this.clientAuthMethod = clientAuthMethod; }
    public String getExtraTokenParamsJson() { return extraTokenParamsJson; }
    public void setExtraTokenParamsJson(String extraTokenParamsJson) { this.extraTokenParamsJson = extraTokenParamsJson; }
    public String getRedirectUri() { return redirectUri; }
    public void setRedirectUri(String redirectUri) { this.redirectUri = redirectUri; }
    public String getAccessTokenEnc() { return accessTokenEnc; }
    public void setAccessTokenEnc(String accessTokenEnc) { this.accessTokenEnc = accessTokenEnc; }
    public String getRefreshTokenEnc() { return refreshTokenEnc; }
    public void setRefreshTokenEnc(String refreshTokenEnc) { this.refreshTokenEnc = refreshTokenEnc; }
    public Instant getTokenExpiresAt() { return tokenExpiresAt; }
    public void setTokenExpiresAt(Instant tokenExpiresAt) { this.tokenExpiresAt = tokenExpiresAt; }
    public Instant getTokenObtainedAt() { return tokenObtainedAt; }
    public void setTokenObtainedAt(Instant tokenObtainedAt) { this.tokenObtainedAt = tokenObtainedAt; }
    public Instant getLastTestAt() { return lastTestAt; }
    public void setLastTestAt(Instant lastTestAt) { this.lastTestAt = lastTestAt; }
    public Boolean getLastTestOk() { return lastTestOk; }
    public void setLastTestOk(Boolean lastTestOk) { this.lastTestOk = lastTestOk; }
    public String getLastTestMessage() { return lastTestMessage; }
    public void setLastTestMessage(String lastTestMessage) { this.lastTestMessage = lastTestMessage; }
    public Instant getCreatedAt() { return createdAt; }
    public Instant getUpdatedAt() { return updatedAt; }
}
