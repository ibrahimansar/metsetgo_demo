package com.medsetgo.integration.hub.service;

import com.medsetgo.integration.hub.engine.SchemaInference;
import com.medsetgo.integration.hub.model.AuthType;
import com.medsetgo.integration.hub.model.CanonicalEntity;
import com.medsetgo.integration.hub.model.Direction;
import com.medsetgo.integration.hub.model.FieldMapping;
import com.medsetgo.integration.hub.model.PaginationType;
import com.medsetgo.integration.hub.model.SyncMode;
import com.medsetgo.integration.hub.model.SystemType;

import java.time.Instant;
import java.util.List;

/** What the admin console reads and writes. Secrets go in, never come out — only "is set" flags do. */
public final class Dtos {

    private Dtos() {
    }

    public record SecretFlags(boolean password, boolean apiKey, boolean bearerToken, boolean clientSecret) {
    }

    public record TokenState(boolean hasAccessToken, boolean hasRefreshToken, Instant expiresAt, Instant obtainedAt) {
    }

    public record ConnectionView(
            String id, String tenantId, String name, SystemType systemType, String description, String baseUrl,
            boolean enabled, int timeoutMs, String defaultHeadersJson, String defaultQueryJson, boolean csrfFetch,
            String csrfFetchPath, AuthType authType, String username, String apiKeyName, String apiKeyLocation,
            String tokenUrl, String authorizeUrl, String clientId, String scope, String audience, String clientAuthMethod,
            String extraTokenParamsJson, String redirectUri, SecretFlags secrets, TokenState token,
            Instant lastTestAt, Boolean lastTestOk, String lastTestMessage, int endpointCount,
            Instant createdAt, Instant updatedAt
    ) {
    }

    /** For secrets: null keeps what is stored, "" clears it, anything else replaces it. */
    public record ConnectionRequest(
            String name, SystemType systemType, String description, String baseUrl, Boolean enabled, Integer timeoutMs,
            String defaultHeadersJson, String defaultQueryJson, Boolean csrfFetch, String csrfFetchPath,
            AuthType authType, String username, String password, String apiKeyName, String apiKeyLocation,
            String apiKeyValue, String bearerToken, String tokenUrl, String authorizeUrl, String clientId,
            String clientSecret, String scope, String audience, String clientAuthMethod, String extraTokenParamsJson,
            String redirectUri
    ) {
    }

    public record EndpointView(
            String id, String tenantId, String connectionId, String connectionName, String name, CanonicalEntity entity,
            Direction direction, String method, String path, String queryParamsJson, String headersJson,
            String requestBodyTemplate, String recordsPath, PaginationType paginationType, String pageParam,
            String pageSizeParam, int pageSize, int pageStart, String nextLinkPath, int maxPages,
            CanonicalEntity fanOutEntity, String filterPath, String filterValue, SyncMode syncMode, int scheduleMinutes,
            boolean enabled, String responseErrorPath, String responseErrorField, String responseErrorValues,
            String responseErrorMessageField, List<FieldMapping> mappings, List<SchemaInference.SourceField> sourceFields,
            boolean hasSample, Instant discoveredAt, Instant lastSyncAt, String lastSyncStatus, String lastSyncMessage,
            Instant createdAt, Instant updatedAt
    ) {
    }

    public record EndpointRequest(
            String connectionId, String name, CanonicalEntity entity, String method, String path, String queryParamsJson,
            String headersJson, String requestBodyTemplate, String recordsPath, PaginationType paginationType,
            String pageParam, String pageSizeParam, Integer pageSize, Integer pageStart, String nextLinkPath,
            Integer maxPages, CanonicalEntity fanOutEntity, String filterPath, String filterValue, SyncMode syncMode,
            Integer scheduleMinutes, Boolean enabled, String responseErrorPath, String responseErrorField,
            String responseErrorValues, String responseErrorMessageField, List<FieldMapping> mappings
    ) {
    }

    public record TestStep(String name, boolean ok, String detail, Long durationMs) {
    }

    public record TestResult(boolean ok, List<TestStep> steps) {
    }

    public record PresetRequest(
            String presetId, String name, String baseUrl, AuthType authType, String username, String password,
            String apiKeyName, String apiKeyValue, String tokenUrl, String authorizeUrl, String clientId,
            String clientSecret, String scope
    ) {
    }

    public record RunView(
            String id, String endpointId, String endpointName, CanonicalEntity entity, Direction direction,
            String trigger, String status, Instant startedAt, Instant finishedAt, long durationMs, int requests,
            int fetched, int upserted, int removed, int failed, String message, String errorsJson,
            String requestSnippet, String responseSnippet
    ) {
    }
}
