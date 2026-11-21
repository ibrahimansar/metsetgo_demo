package com.medsetgo.integration.hub.service;

import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.medsetgo.api.error.ApiErrors;
import com.medsetgo.audit.AuditAction;
import com.medsetgo.audit.AuditService;
import com.medsetgo.audit.Changes;
import com.medsetgo.integration.hub.http.ConnectorHttpClient;
import com.medsetgo.integration.hub.http.HttpCall;
import com.medsetgo.integration.hub.http.HttpResult;
import com.medsetgo.integration.hub.http.OAuthService;
import com.medsetgo.integration.hub.http.SecretCipher;
import com.medsetgo.integration.hub.model.AuthType;
import com.medsetgo.integration.hub.model.Direction;
import com.medsetgo.integration.hub.model.FieldDef;
import com.medsetgo.integration.hub.model.FieldMapping;
import com.medsetgo.integration.hub.model.IntegrationConnection;
import com.medsetgo.integration.hub.model.IntegrationEndpoint;
import com.medsetgo.integration.hub.model.PaginationType;
import com.medsetgo.integration.hub.model.SyncRun;
import com.medsetgo.integration.hub.model.TransformType;
import com.medsetgo.integration.hub.repo.ConnectionRepository;
import com.medsetgo.integration.hub.repo.EndpointRepository;
import com.medsetgo.integration.hub.repo.MirrorRecordRepository;
import com.medsetgo.integration.hub.repo.SyncRunRepository;
import com.medsetgo.integration.hub.service.Dtos.ConnectionRequest;
import com.medsetgo.integration.hub.service.Dtos.ConnectionView;
import com.medsetgo.integration.hub.service.Dtos.EndpointRequest;
import com.medsetgo.integration.hub.service.Dtos.EndpointView;
import com.medsetgo.integration.hub.service.Dtos.RunView;
import com.medsetgo.integration.hub.service.Dtos.TestResult;
import com.medsetgo.integration.hub.service.Dtos.TestStep;
import com.medsetgo.tenant.TenantRepository;
import org.springframework.data.domain.PageRequest;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.net.URI;
import java.time.Instant;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/** Create, edit, test and delete one customer's connections and endpoints. */
@Service
public class IntegrationAdminService {

    private static final Set<String> METHODS = Set.of("GET", "POST", "PUT", "PATCH");

    private final TenantRepository tenants;
    private final ConnectionRepository connections;
    private final EndpointRepository endpoints;
    private final MirrorRecordRepository mirrorRecords;
    private final SyncRunRepository runs;
    private final SecretCipher cipher;
    private final OAuthService oauth;
    private final ConnectorHttpClient http;
    private final DiscoveryService discovery;
    private final PresetCatalog presets;
    private final MirrorStore mirror;
    private final ObjectMapper mapper;
    private final AuditService audit;

    public IntegrationAdminService(TenantRepository tenants, ConnectionRepository connections, EndpointRepository endpoints,
                                   MirrorRecordRepository mirrorRecords, SyncRunRepository runs, SecretCipher cipher,
                                   OAuthService oauth, ConnectorHttpClient http, DiscoveryService discovery,
                                   PresetCatalog presets, MirrorStore mirror, ObjectMapper mapper, AuditService audit) {
        this.audit = audit;
        this.tenants = tenants;
        this.connections = connections;
        this.endpoints = endpoints;
        this.mirrorRecords = mirrorRecords;
        this.runs = runs;
        this.cipher = cipher;
        this.oauth = oauth;
        this.http = http;
        this.discovery = discovery;
        this.presets = presets;
        this.mirror = mirror;
        this.mapper = mapper;
    }

    public void requireTenant(String tenantId) {
        if (!tenants.existsById(tenantId)) throw new ApiErrors.NotFound("Customer '%s' not found".formatted(tenantId));
    }

    // =============================================================== connections

    public List<ConnectionView> connections(String tenantId) {
        requireTenant(tenantId);
        return connections.findByTenantIdOrderByNameAsc(tenantId).stream().map(this::view).toList();
    }

    public ConnectionView connection(String tenantId, String id) {
        return view(requireConnection(tenantId, id));
    }

    @Transactional
    public ConnectionView createConnection(String tenantId, ConnectionRequest request) {
        requireTenant(tenantId);
        IntegrationConnection c = new IntegrationConnection(tenantId, null);
        apply(c, request);
        validate(c);
        connections.save(c);
        audit.record(tenantId, AuditAction.CONNECTION_CREATED, target(c), "Created connection %s".formatted(c.getName()),
                Changes.diff(Map.of(), snapshot(c)));
        return view(c);
    }

    @Transactional
    public ConnectionView updateConnection(String tenantId, String id, ConnectionRequest request) {
        IntegrationConnection c = requireConnection(tenantId, id);
        Map<String, Object> snapshotBefore = snapshot(c);
        Dtos.SecretFlags secretsBefore = new Dtos.SecretFlags(c.getPasswordEnc() != null, c.getApiKeyValueEnc() != null,
                c.getBearerTokenEnc() != null, c.getClientSecretEnc() != null);
        AuthType before = c.getAuthType();
        String tokenUrlBefore = c.getTokenUrl();
        String clientBefore = c.getClientId();
        apply(c, request);
        validate(c);
        // New credentials or a new flow make any cached token meaningless.
        if (before != c.getAuthType() || !eq(tokenUrlBefore, c.getTokenUrl()) || !eq(clientBefore, c.getClientId())
                || request.clientSecret() != null || request.password() != null) {
            c.clearToken();
        }
        c.touch();
        connections.save(c);
        Changes changes = Changes.diff(snapshotBefore, snapshot(c))
                .secret("password", secretsBefore.password(), request.password())
                .secret("apiKey", secretsBefore.apiKey(), request.apiKeyValue())
                .secret("bearerToken", secretsBefore.bearerToken(), request.bearerToken())
                .secret("clientSecret", secretsBefore.clientSecret(), request.clientSecret());
        if (!changes.isEmpty()) {
            audit.record(tenantId, AuditAction.CONNECTION_UPDATED, target(c), "Changed connection %s".formatted(c.getName()), changes);
        }
        return view(c);
    }

    @Transactional
    public void deleteConnection(String tenantId, String id) {
        IntegrationConnection c = requireConnection(tenantId, id);
        for (IntegrationEndpoint e : endpoints.findByConnectionIdOrderByNameAsc(id)) {
            deleteEndpointInternal(e);
        }
        connections.delete(c);
        mirror.invalidate(tenantId);
        audit.record(tenantId, AuditAction.CONNECTION_DELETED, target(c),
                "Deleted connection %s with its endpoints and mirrored data".formatted(c.getName()), Changes.diff(snapshot(c), Map.of()));
    }

    @Transactional
    public ConnectionView clearToken(String tenantId, String id) {
        IntegrationConnection c = requireConnection(tenantId, id);
        c.clearToken();
        connections.save(c);
        audit.record(tenantId, AuditAction.OAUTH_TOKENS_CLEARED, target(c), "Forgot the OAuth tokens of %s".formatted(c.getName()));
        return view(c);
    }

    public String authorizeUrl(String tenantId, String id, String redirectBase) {
        return oauth.authorizationUrl(requireConnection(tenantId, id), redirectBase);
    }

    /** Proves the connection end to end: token (if OAuth), then one request. */
    public TestResult test(String tenantId, String id, String testPath) {
        IntegrationConnection c = requireConnection(tenantId, id);
        List<TestStep> steps = new ArrayList<>();
        boolean ok = true;

        if (c.getAuthType().isOAuth()) {
            long t0 = System.currentTimeMillis();
            try {
                if (c.getAuthType() != AuthType.OAUTH2_AUTHORIZATION_CODE) oauth.invalidate(c.getId());
                String token = oauth.accessToken(c.getId());
                steps.add(new TestStep("Obtain OAuth access token", true,
                        "Token obtained (" + token.length() + " chars)", System.currentTimeMillis() - t0));
            } catch (RuntimeException e) {
                ok = false;
                steps.add(new TestStep("Obtain OAuth access token", false, e.getMessage(), System.currentTimeMillis() - t0));
            }
        }

        if (ok) {
            String path = testPath != null && !testPath.isBlank() ? testPath
                    : c.isCsrfFetch() && c.getCsrfFetchPath() != null ? c.getCsrfFetchPath() : "";
            try {
                HttpCall call = c.isCsrfFetch()
                        ? new HttpCall("GET", path, null, Map.of("x-csrf-token", "Fetch"), null)
                        : HttpCall.get(path);
                HttpResult r = http.open(requireConnection(tenantId, id)).execute(call);
                boolean reachable = r.status() < 500 && r.status() != 401 && r.status() != 403;
                String detail = "%s %s → HTTP %d".formatted(r.method(), r.url(), r.status());
                if (c.isCsrfFetch() && r.header("x-csrf-token") != null) detail += " · CSRF token issued";
                if (r.status() == 401 || r.status() == 403) detail += " · credentials rejected";
                if (r.status() == 404) detail += " · server reachable, path not found (fine for a base URL)";
                steps.add(new TestStep("Call " + (path.isBlank() ? "base URL" : path), reachable, detail, r.durationMs()));
                ok = reachable;
            } catch (RuntimeException e) {
                ok = false;
                steps.add(new TestStep("Call " + (path.isBlank() ? "base URL" : path), false, e.getMessage(), null));
            }
        }

        IntegrationConnection fresh = requireConnection(tenantId, id);
        fresh.setLastTestAt(Instant.now());
        fresh.setLastTestOk(ok);
        fresh.setLastTestMessage(steps.isEmpty() ? null : steps.get(steps.size() - 1).detail());
        connections.save(fresh);
        return new TestResult(ok, steps);
    }

    @Transactional
    public ConnectionView applyPreset(String tenantId, Dtos.PresetRequest request) {
        requireTenant(tenantId);
        PresetCatalog.Preset preset = presets.get(request.presetId());
        IntegrationConnection c = new IntegrationConnection(tenantId, blank(request.name()) ? preset.name() : request.name());
        c.setSystemType(preset.systemType());
        c.setDescription(preset.description());
        c.setBaseUrl(request.baseUrl());
        c.setAuthType(request.authType() == null ? preset.defaultAuthType() : request.authType());
        preset.connectionDefaults().accept(c);
        c.setUsername(emptyToNull(request.username()));
        c.setPasswordEnc(cipher.encrypt(request.password()));
        c.setApiKeyName(emptyToNull(request.apiKeyName()));
        c.setApiKeyValueEnc(cipher.encrypt(request.apiKeyValue()));
        c.setTokenUrl(emptyToNull(request.tokenUrl()));
        c.setAuthorizeUrl(emptyToNull(request.authorizeUrl()));
        c.setClientId(emptyToNull(request.clientId()));
        c.setClientSecretEnc(cipher.encrypt(request.clientSecret()));
        c.setScope(emptyToNull(request.scope()));
        validate(c);
        connections.save(c);
        List<String> created = new ArrayList<>();
        for (IntegrationEndpoint e : preset.builder().apply(tenantId, c.getId())) {
            endpoints.save(e);
            created.add(e.getName());
        }
        audit.record(tenantId, AuditAction.CONNECTION_CREATED, target(c),
                "Created connection %s from preset '%s' with %d endpoint(s)".formatted(c.getName(), preset.name(), created.size()),
                Changes.diff(Map.of(), snapshot(c)).note("endpoints", String.join(", ", created)));
        return view(c);
    }

    // ================================================================= endpoints

    public List<EndpointView> endpoints(String tenantId, String connectionId) {
        requireTenant(tenantId);
        List<IntegrationEndpoint> list = connectionId == null
                ? endpoints.findByTenantIdOrderByNameAsc(tenantId)
                : endpoints.findByConnectionIdOrderByNameAsc(requireConnection(tenantId, connectionId).getId());
        return list.stream().map(this::view).toList();
    }

    public EndpointView endpoint(String tenantId, String id) {
        return view(requireEndpoint(tenantId, id));
    }

    @Transactional
    public EndpointView createEndpoint(String tenantId, EndpointRequest request) {
        requireTenant(tenantId);
        if (request.entity() == null) throw new ApiErrors.BadRequest("Choose which data this endpoint provides");
        IntegrationConnection connection = requireConnection(tenantId, request.connectionId());
        IntegrationEndpoint e = new IntegrationEndpoint(tenantId, connection.getId(), request.name(), request.entity());
        apply(tenantId, e, request);
        validate(e);
        endpoints.save(e);
        audit.record(tenantId, AuditAction.ENDPOINT_CREATED, target(e), "Created endpoint %s for %s".formatted(e.getName(), e.getEntity().getLabel()),
                Changes.diff(Map.of(), snapshot(e)));
        return view(e);
    }

    @Transactional
    public EndpointView updateEndpoint(String tenantId, String id, EndpointRequest request) {
        IntegrationEndpoint e = requireEndpoint(tenantId, id);
        Map<String, Object> before = snapshot(e);
        Map<String, String> mappingsBefore = mappingSnapshot(e.getMappings());
        apply(tenantId, e, request);
        validate(e);
        e.touch();
        endpoints.save(e);
        Changes changes = Changes.diff(before, snapshot(e));
        if (!changes.isEmpty()) audit.record(tenantId, AuditAction.ENDPOINT_UPDATED, target(e), "Changed endpoint %s".formatted(e.getName()), changes);
        Changes mapping = Changes.diff(mappingsBefore, mappingSnapshot(e.getMappings()));
        if (!mapping.isEmpty()) audit.record(tenantId, AuditAction.MAPPING_CHANGED, target(e), "Changed the mapping of %s".formatted(e.getName()), mapping);
        return view(e);
    }

    @Transactional
    public EndpointView saveMappings(String tenantId, String id, List<FieldMapping> mappings) {
        IntegrationEndpoint e = requireEndpoint(tenantId, id);
        Map<String, String> before = mappingSnapshot(e.getMappings());
        e.setMappings(clean(mappings));
        validate(e);
        e.touch();
        endpoints.save(e);
        Changes changes = Changes.diff(before, mappingSnapshot(e.getMappings()));
        if (!changes.isEmpty()) {
            audit.record(tenantId, AuditAction.MAPPING_CHANGED, target(e), "Changed the mapping of %s".formatted(e.getName()), changes);
        }
        return view(e);
    }

    @Transactional
    public void deleteEndpoint(String tenantId, String id) {
        IntegrationEndpoint e = requireEndpoint(tenantId, id);
        deleteEndpointInternal(e);
        mirror.invalidate(tenantId);
        audit.record(tenantId, AuditAction.ENDPOINT_DELETED, target(e), "Deleted endpoint %s and what it mirrored".formatted(e.getName()),
                Changes.diff(snapshot(e), Map.of()));
    }

    // ================================================================== audit

    private static AuditService.Target target(IntegrationConnection c) {
        return AuditService.Target.of("CONNECTION", c.getId(), c.getName());
    }

    private static AuditService.Target target(IntegrationEndpoint e) {
        return AuditService.Target.of("ENDPOINT", e.getId(), e.getName());
    }

    /** What an admin set on a connection, secrets excluded (those are recorded as "changed" only). */
    private static Map<String, Object> snapshot(IntegrationConnection c) {
        Map<String, Object> m = new java.util.LinkedHashMap<>();
        m.put("name", c.getName());
        m.put("systemType", c.getSystemType());
        m.put("baseUrl", c.getBaseUrl());
        m.put("enabled", c.isEnabled());
        m.put("timeoutMs", c.getTimeoutMs());
        m.put("defaultHeaders", c.getDefaultHeadersJson());
        m.put("defaultQuery", c.getDefaultQueryJson());
        m.put("csrfFetch", c.isCsrfFetch());
        m.put("csrfFetchPath", c.getCsrfFetchPath());
        m.put("authType", c.getAuthType());
        m.put("username", c.getUsername());
        m.put("apiKeyName", c.getApiKeyName());
        m.put("apiKeyLocation", c.getAuthType() == AuthType.API_KEY ? c.getApiKeyLocation() : null);
        m.put("tokenUrl", c.getTokenUrl());
        m.put("authorizeUrl", c.getAuthorizeUrl());
        m.put("clientId", c.getClientId());
        m.put("scope", c.getScope());
        m.put("audience", c.getAudience());
        m.put("clientAuthMethod", c.getAuthType().isOAuth() ? c.getClientAuthMethod() : null);
        m.put("extraTokenParams", c.getExtraTokenParamsJson());
        m.put("redirectUri", c.getRedirectUri());
        return m;
    }

    private static Map<String, Object> snapshot(IntegrationEndpoint e) {
        Map<String, Object> m = new java.util.LinkedHashMap<>();
        m.put("name", e.getName());
        m.put("entity", e.getEntity());
        m.put("connectionId", e.getConnectionId());
        m.put("method", e.getMethod());
        m.put("path", e.getPath());
        m.put("queryParams", e.getQueryParamsJson());
        m.put("headers", e.getHeadersJson());
        m.put("requestBodyTemplate", e.getRequestBodyTemplate());
        m.put("recordsPath", e.getRecordsPath());
        m.put("pagination", e.getPaginationType());
        m.put("pageParam", e.getPageParam());
        m.put("pageSizeParam", e.getPageSizeParam());
        m.put("pageSize", e.getPaginationType() == PaginationType.NONE ? null : e.getPageSize());
        m.put("nextLinkPath", e.getNextLinkPath());
        m.put("maxPages", e.getPaginationType() == PaginationType.NONE ? null : e.getMaxPages());
        m.put("fanOut", e.getFanOutEntity());
        m.put("filter", e.getFilterPath() == null ? null : e.getFilterPath() + " in " + e.getFilterValue());
        m.put("syncMode", e.getSyncMode());
        m.put("scheduleMinutes", e.getScheduleMinutes());
        m.put("enabled", e.isEnabled());
        m.put("errorDetection", e.getResponseErrorPath() == null ? null
                : "%s.%s in %s".formatted(e.getResponseErrorPath(), e.getResponseErrorField(), e.getResponseErrorValues()));
        return m;
    }

    /** One line per mapped field: "source → transform(arg) | default". */
    private static Map<String, String> mappingSnapshot(List<FieldMapping> mappings) {
        Map<String, String> m = new java.util.TreeMap<>();
        for (FieldMapping f : mappings) {
            StringBuilder b = new StringBuilder(f.getSourcePath() == null ? "∅" : f.getSourcePath());
            if (f.getTransform() != TransformType.NONE) {
                b.append(" → ").append(f.getTransform().name().toLowerCase());
                if (f.getTransformArg() != null) b.append("(").append(f.getTransformArg()).append(")");
            }
            if (f.getDefaultValue() != null) b.append(" | default ").append(f.getDefaultValue());
            m.put(f.getTargetField(), b.toString());
        }
        return m;
    }

    private void deleteEndpointInternal(IntegrationEndpoint e) {
        // What it mirrored goes with it: data with no source would never refresh again.
        mirrorRecords.deleteByEndpointId(e.getId());
        endpoints.delete(e);
    }

    public List<RunView> runs(String tenantId, String endpointId, int limit) {
        requireTenant(tenantId);
        List<SyncRun> list = endpointId == null
                ? runs.findByTenantIdOrderByStartedAtDesc(tenantId, PageRequest.of(0, limit))
                : runs.findByEndpointIdOrderByStartedAtDesc(requireEndpoint(tenantId, endpointId).getId(), PageRequest.of(0, limit));
        return list.stream().map(IntegrationAdminService::view).toList();
    }

    // ================================================================== mapping

    private void apply(IntegrationConnection c, ConnectionRequest r) {
        if (r.name() != null) c.setName(r.name().trim());
        if (r.systemType() != null) c.setSystemType(r.systemType());
        if (r.description() != null) c.setDescription(r.description());
        if (r.baseUrl() != null) c.setBaseUrl(r.baseUrl().trim());
        if (r.enabled() != null) c.setEnabled(r.enabled());
        if (r.timeoutMs() != null) c.setTimeoutMs(r.timeoutMs());
        if (r.defaultHeadersJson() != null) c.setDefaultHeadersJson(emptyToNull(r.defaultHeadersJson()));
        if (r.defaultQueryJson() != null) c.setDefaultQueryJson(emptyToNull(r.defaultQueryJson()));
        if (r.csrfFetch() != null) c.setCsrfFetch(r.csrfFetch());
        if (r.csrfFetchPath() != null) c.setCsrfFetchPath(emptyToNull(r.csrfFetchPath()));
        if (r.authType() != null) c.setAuthType(r.authType());
        if (r.username() != null) c.setUsername(emptyToNull(r.username()));
        if (r.apiKeyName() != null) c.setApiKeyName(emptyToNull(r.apiKeyName()));
        if (r.apiKeyLocation() != null) c.setApiKeyLocation(r.apiKeyLocation());
        if (r.tokenUrl() != null) c.setTokenUrl(emptyToNull(r.tokenUrl()));
        if (r.authorizeUrl() != null) c.setAuthorizeUrl(emptyToNull(r.authorizeUrl()));
        if (r.clientId() != null) c.setClientId(emptyToNull(r.clientId()));
        if (r.scope() != null) c.setScope(emptyToNull(r.scope()));
        if (r.audience() != null) c.setAudience(emptyToNull(r.audience()));
        if (r.clientAuthMethod() != null) c.setClientAuthMethod(r.clientAuthMethod());
        if (r.extraTokenParamsJson() != null) c.setExtraTokenParamsJson(emptyToNull(r.extraTokenParamsJson()));
        if (r.redirectUri() != null) c.setRedirectUri(emptyToNull(r.redirectUri()));
        if (r.password() != null) c.setPasswordEnc(cipher.encrypt(r.password()));
        if (r.apiKeyValue() != null) c.setApiKeyValueEnc(cipher.encrypt(r.apiKeyValue()));
        if (r.bearerToken() != null) c.setBearerTokenEnc(cipher.encrypt(r.bearerToken()));
        if (r.clientSecret() != null) c.setClientSecretEnc(cipher.encrypt(r.clientSecret()));
    }

    private void validate(IntegrationConnection c) {
        if (blank(c.getName())) throw new ApiErrors.BadRequest("Name is required");
        requireUrl("Base URL", c.getBaseUrl());
        requireJsonObject("Default headers", c.getDefaultHeadersJson());
        requireJsonObject("Default query parameters", c.getDefaultQueryJson());
        requireJsonObject("Extra token parameters", c.getExtraTokenParamsJson());
        if (c.getTimeoutMs() < 1000 || c.getTimeoutMs() > 120_000) throw new ApiErrors.BadRequest("Timeout must be between 1000 and 120000 ms");
        switch (c.getAuthType()) {
            case BASIC -> { if (blank(c.getUsername())) throw new ApiErrors.BadRequest("Basic auth needs a username"); }
            case API_KEY -> { if (c.getApiKeyValueEnc() == null) throw new ApiErrors.BadRequest("API key auth needs a key value"); }
            case BEARER_TOKEN -> { if (c.getBearerTokenEnc() == null) throw new ApiErrors.BadRequest("Bearer auth needs a token"); }
            case OAUTH2_CLIENT_CREDENTIALS, OAUTH2_PASSWORD, OAUTH2_AUTHORIZATION_CODE -> {
                requireUrl("Token URL", c.getTokenUrl());
                if (blank(c.getClientId())) throw new ApiErrors.BadRequest("OAuth needs a client id");
                if (c.getAuthType() == AuthType.OAUTH2_PASSWORD && blank(c.getUsername())) {
                    throw new ApiErrors.BadRequest("The password grant needs a username");
                }
                if (c.getAuthType() == AuthType.OAUTH2_AUTHORIZATION_CODE) requireUrl("Authorize URL", c.getAuthorizeUrl());
                if (!blank(c.getRedirectUri())) requireUrl("Redirect URI", c.getRedirectUri());
            }
            case NONE -> { }
        }
    }

    private void apply(String tenantId, IntegrationEndpoint e, EndpointRequest r) {
        if (r.connectionId() != null) e.setConnectionId(requireConnection(tenantId, r.connectionId()).getId());
        if (r.name() != null) e.setName(r.name().trim());
        if (r.entity() != null) e.setEntity(r.entity());
        if (r.method() != null) e.setMethod(r.method().toUpperCase());
        if (r.path() != null) e.setPath(r.path().trim());
        if (r.queryParamsJson() != null) e.setQueryParamsJson(emptyToNull(r.queryParamsJson()));
        if (r.headersJson() != null) e.setHeadersJson(emptyToNull(r.headersJson()));
        if (r.requestBodyTemplate() != null) e.setRequestBodyTemplate(emptyToNull(r.requestBodyTemplate()));
        if (r.recordsPath() != null) e.setRecordsPath(r.recordsPath().trim());
        if (r.paginationType() != null) e.setPaginationType(r.paginationType());
        if (r.pageParam() != null) e.setPageParam(emptyToNull(r.pageParam()));
        if (r.pageSizeParam() != null) e.setPageSizeParam(emptyToNull(r.pageSizeParam()));
        if (r.pageSize() != null) e.setPageSize(r.pageSize());
        if (r.pageStart() != null) e.setPageStart(r.pageStart());
        if (r.nextLinkPath() != null) e.setNextLinkPath(emptyToNull(r.nextLinkPath()));
        if (r.maxPages() != null) e.setMaxPages(r.maxPages());
        // Fan-out is nullable on purpose, so the request always states it.
        e.setFanOutEntity(r.fanOutEntity());
        if (r.filterPath() != null) e.setFilterPath(emptyToNull(r.filterPath()));
        if (r.filterValue() != null) e.setFilterValue(emptyToNull(r.filterValue()));
        if (r.syncMode() != null) e.setSyncMode(r.syncMode());
        if (r.scheduleMinutes() != null) e.setScheduleMinutes(r.scheduleMinutes());
        if (r.enabled() != null) e.setEnabled(r.enabled());
        if (r.responseErrorPath() != null) e.setResponseErrorPath(emptyToNull(r.responseErrorPath()));
        if (r.responseErrorField() != null) e.setResponseErrorField(emptyToNull(r.responseErrorField()));
        if (r.responseErrorValues() != null) e.setResponseErrorValues(emptyToNull(r.responseErrorValues()));
        if (r.responseErrorMessageField() != null) e.setResponseErrorMessageField(emptyToNull(r.responseErrorMessageField()));
        if (r.mappings() != null) e.setMappings(clean(r.mappings()));
    }

    private static List<FieldMapping> clean(List<FieldMapping> mappings) {
        if (mappings == null) return List.of();
        return mappings.stream()
                .filter(m -> m != null && !blank(m.getTargetField()))
                .map(m -> new FieldMapping(m.getTargetField().trim(), emptyToNull(m.getSourcePath()),
                        m.getTransform(), emptyToNull(m.getTransformArg()), emptyToNull(m.getDefaultValue())))
                .toList();
    }

    private void validate(IntegrationEndpoint e) {
        if (blank(e.getName())) throw new ApiErrors.BadRequest("Endpoint name is required");
        if (blank(e.getPath())) throw new ApiErrors.BadRequest("Path is required (use / for the base URL)");
        if (!METHODS.contains(e.getMethod())) throw new ApiErrors.BadRequest("Method must be one of " + METHODS);
        requireJsonObject("Query parameters", e.getQueryParamsJson());
        requireJsonObject("Headers", e.getHeadersJson());
        if (!blank(e.getRequestBodyTemplate())) {
            try {
                mapper.readTree(e.getRequestBodyTemplate());
            } catch (Exception ex) {
                throw new ApiErrors.BadRequest("Request body template is not valid JSON");
            }
        }
        if (e.getDirection() == Direction.INBOUND) {
            if ((e.getPaginationType() == PaginationType.OFFSET || e.getPaginationType() == PaginationType.PAGE) && blank(e.getPageParam())) {
                throw new ApiErrors.BadRequest("Offset and page pagination need the name of the offset/page parameter");
            }
            if (e.getPaginationType() == PaginationType.NEXT_LINK && blank(e.getNextLinkPath())) {
                throw new ApiErrors.BadRequest("Next-link pagination needs the path of the next link in the response");
            }
            if (e.getPageSize() < 1 || e.getPageSize() > 10_000) throw new ApiErrors.BadRequest("Page size must be 1–10000");
            if (e.getMaxPages() < 1 || e.getMaxPages() > 10_000) throw new ApiErrors.BadRequest("Max pages must be 1–10000");
            if (e.getScheduleMinutes() < 0) throw new ApiErrors.BadRequest("Schedule cannot be negative");
            if (e.getFanOutEntity() != null && (e.getFanOutEntity() == e.getEntity()
                    || e.getFanOutEntity().getDirection() != Direction.INBOUND)) {
                throw new ApiErrors.BadRequest("Fan-out must be over a different inbound entity");
            }
        } else if (e.getFanOutEntity() != null) {
            throw new ApiErrors.BadRequest("Outbound endpoints cannot fan out");
        }
        Set<String> seen = new HashSet<>();
        for (FieldMapping m : e.getMappings()) {
            FieldDef field = e.getEntity().field(m.getTargetField())
                    .orElseThrow(() -> new ApiErrors.BadRequest("'%s' is not a field of %s".formatted(m.getTargetField(), e.getEntity().getLabel())));
            if (!seen.add(field.name())) throw new ApiErrors.BadRequest("'%s' is mapped twice".formatted(field.name()));
            TransformType t = m.getTransform();
            if ((t == TransformType.VALUE_MAP || t == TransformType.CONSTANT || t == TransformType.TEMPLATE) && blank(m.getTransformArg())) {
                throw new ApiErrors.BadRequest("%s on '%s' needs an argument".formatted(t, field.name()));
            }
            if (t != TransformType.CONSTANT && t != TransformType.TEMPLATE && blank(m.getSourcePath())) {
                throw new ApiErrors.BadRequest("'%s' needs a source path (or a CONSTANT / TEMPLATE transform)".formatted(field.name()));
            }
        }
    }

    // ===================================================================== views

    private ConnectionView view(IntegrationConnection c) {
        return new ConnectionView(c.getId(), c.getTenantId(), c.getName(), c.getSystemType(), c.getDescription(),
                c.getBaseUrl(), c.isEnabled(), c.getTimeoutMs(), c.getDefaultHeadersJson(), c.getDefaultQueryJson(),
                c.isCsrfFetch(), c.getCsrfFetchPath(), c.getAuthType(), c.getUsername(), c.getApiKeyName(),
                c.getApiKeyLocation(), c.getTokenUrl(), c.getAuthorizeUrl(), c.getClientId(), c.getScope(),
                c.getAudience(), c.getClientAuthMethod(), c.getExtraTokenParamsJson(), c.getRedirectUri(),
                new Dtos.SecretFlags(c.getPasswordEnc() != null, c.getApiKeyValueEnc() != null,
                        c.getBearerTokenEnc() != null, c.getClientSecretEnc() != null),
                new Dtos.TokenState(c.getAccessTokenEnc() != null, c.getRefreshTokenEnc() != null,
                        c.getTokenExpiresAt(), c.getTokenObtainedAt()),
                c.getLastTestAt(), c.getLastTestOk(), c.getLastTestMessage(),
                endpoints.findByConnectionIdOrderByNameAsc(c.getId()).size(), c.getCreatedAt(), c.getUpdatedAt());
    }

    private EndpointView view(IntegrationEndpoint e) {
        String connectionName = connections.findById(e.getConnectionId()).map(IntegrationConnection::getName).orElse("?");
        return new EndpointView(e.getId(), e.getTenantId(), e.getConnectionId(), connectionName, e.getName(), e.getEntity(),
                e.getDirection(), e.getMethod(), e.getPath(), e.getQueryParamsJson(), e.getHeadersJson(),
                e.getRequestBodyTemplate(), e.getRecordsPath(), e.getPaginationType(), e.getPageParam(),
                e.getPageSizeParam(), e.getPageSize(), e.getPageStart(), e.getNextLinkPath(), e.getMaxPages(),
                e.getFanOutEntity(), e.getFilterPath(), e.getFilterValue(), e.getSyncMode(), e.getScheduleMinutes(),
                e.isEnabled(), e.getResponseErrorPath(), e.getResponseErrorField(), e.getResponseErrorValues(),
                e.getResponseErrorMessageField(), List.copyOf(e.getMappings()), discovery.storedFields(e),
                e.getSampleJson() != null, e.getDiscoveredAt(), e.getLastSyncAt(), e.getLastSyncStatus(),
                e.getLastSyncMessage(), e.getCreatedAt(), e.getUpdatedAt());
    }

    static RunView view(SyncRun r) {
        return new RunView(r.getId(), r.getEndpointId(), r.getEndpointName(), r.getEntity(), r.getDirection(),
                r.getTrigger().name(), r.getStatus().name(), r.getStartedAt(), r.getFinishedAt(), r.durationMs(),
                r.getRequests(), r.getFetched(), r.getUpserted(), r.getRemoved(), r.getFailed(), r.getMessage(),
                r.getErrorsJson(), r.getRequestSnippet(), r.getResponseSnippet());
    }

    // ================================================================== helpers

    IntegrationConnection requireConnection(String tenantId, String id) {
        if (id == null) throw new ApiErrors.BadRequest("Choose a connection");
        return connections.findByIdAndTenantId(id, tenantId).orElseThrow(() -> new ApiErrors.NotFound("Connection not found"));
    }

    IntegrationEndpoint requireEndpoint(String tenantId, String id) {
        return endpoints.findByIdAndTenantId(id, tenantId).orElseThrow(() -> new ApiErrors.NotFound("Endpoint not found"));
    }

    private void requireJsonObject(String label, String json) {
        if (blank(json)) return;
        try {
            mapper.readValue(json, new TypeReference<Map<String, String>>() {});
        } catch (Exception e) {
            throw new ApiErrors.BadRequest(label + " must be a JSON object of string values, e.g. {\"key\":\"value\"}");
        }
    }

    private static void requireUrl(String label, String url) {
        if (blank(url)) throw new ApiErrors.BadRequest(label + " is required");
        try {
            URI uri = URI.create(url.trim());
            if (uri.getScheme() == null || !(uri.getScheme().equals("http") || uri.getScheme().equals("https")) || uri.getHost() == null) {
                throw new IllegalArgumentException();
            }
        } catch (IllegalArgumentException e) {
            throw new ApiErrors.BadRequest(label + " must be an absolute http(s) URL");
        }
    }

    private static boolean blank(String s) {
        return s == null || s.isBlank();
    }

    private static String emptyToNull(String s) {
        return blank(s) ? null : s;
    }

    private static boolean eq(String a, String b) {
        return a == null ? b == null : a.equals(b);
    }
}
