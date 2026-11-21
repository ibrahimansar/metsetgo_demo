package com.medsetgo.api.admin;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.medsetgo.api.error.ApiErrors;
import com.medsetgo.integration.Capability;
import com.medsetgo.integration.hub.model.AuthType;
import com.medsetgo.integration.hub.model.CanonicalEntity;
import com.medsetgo.integration.hub.model.Direction;
import com.medsetgo.integration.hub.model.FieldMapping;
import com.medsetgo.integration.hub.model.IntegrationEndpoint;
import com.medsetgo.integration.hub.model.PaginationType;
import com.medsetgo.integration.hub.model.SyncMode;
import com.medsetgo.integration.hub.model.SyncRun;
import com.medsetgo.integration.hub.model.SystemType;
import com.medsetgo.integration.hub.model.TransformType;
import com.medsetgo.integration.hub.repo.EndpointRepository;
import com.medsetgo.integration.hub.service.BindingService;
import com.medsetgo.integration.hub.service.DiscoveryService;
import com.medsetgo.integration.hub.service.Dtos;
import com.medsetgo.integration.hub.service.IntegrationAdminService;
import com.medsetgo.integration.hub.service.MirrorStore;
import com.medsetgo.integration.hub.service.OutboundService;
import com.medsetgo.integration.hub.service.PresetCatalog;
import com.medsetgo.integration.hub.service.SampleRequests;
import com.medsetgo.integration.hub.service.SyncService;
import com.medsetgo.integration.hub.model.FieldDef;
import org.springframework.core.env.Environment;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.Arrays;
import java.util.List;
import java.util.Map;

/**
 * The admin integration page's API: everything about how one customer's
 * systems feed MedsetGo. All routes are scoped by the customer id in the path.
 */
@RestController
@RequestMapping("/api/admin")
public class AdminIntegrationController {

    private final IntegrationAdminService admin;
    private final DiscoveryService discovery;
    private final SyncService sync;
    private final OutboundService outbound;
    private final BindingService bindings;
    private final PresetCatalog presets;
    private final MirrorStore mirror;
    private final SampleRequests samples;
    private final EndpointRepository endpointRepository;
    private final Environment environment;
    private final ObjectMapper mapper;

    public AdminIntegrationController(IntegrationAdminService admin, DiscoveryService discovery, SyncService sync,
                                      OutboundService outbound, BindingService bindings, PresetCatalog presets,
                                      MirrorStore mirror, SampleRequests samples, EndpointRepository endpointRepository,
                                      Environment environment, ObjectMapper mapper) {
        this.admin = admin;
        this.discovery = discovery;
        this.sync = sync;
        this.outbound = outbound;
        this.bindings = bindings;
        this.presets = presets;
        this.mirror = mirror;
        this.samples = samples;
        this.endpointRepository = endpointRepository;
        this.environment = environment;
        this.mapper = mapper;
    }

    // ------------------------------------------------------------- reference data

    public record Option(String value, String label) {
    }

    public record EntityInfo(String name, String label, String description, Direction direction, String capability,
                             List<FieldDef> fields, List<String> keyFields, List<String> requestFields) {
    }

    public record Catalog(List<EntityInfo> entities, List<Option> capabilities, List<Option> systemTypes,
                          List<Option> authTypes, List<Option> paginationTypes, List<Option> transforms,
                          List<Option> syncModes, List<PresetCatalog.PresetInfo> presets, Map<String, Object> simulator) {
    }

    /** Everything MedsetGo needs from a customer's systems, and every option the forms offer. */
    @GetMapping("/integration/catalog")
    public Catalog catalog() {
        List<EntityInfo> entities = Arrays.stream(CanonicalEntity.values())
                .map(e -> new EntityInfo(e.name(), e.getLabel(), e.getDescription(), e.getDirection(), e.getCapability().name(),
                        e.getFields(), e.keyFields(), e.requestFields()))
                .toList();
        String port = environment.getProperty("local.server.port", environment.getProperty("server.port", "8080"));
        boolean simEnabled = environment.getProperty("medsetgo.simulator.enabled", Boolean.class, true);
        Map<String, Object> simulator = Map.of(
                "enabled", simEnabled,
                "baseUrl", "http://localhost:" + port + "/sim",
                "notes", "A built-in stand-in for a customer ERP: SAP BAPI gateway at /sim/sap, generic REST at /sim/rest/v1, OAuth server at /sim/oauth.",
                "sapOAuthClientId", "medsetgo-acme",
                "sapOAuthClientSecret", "acme-secret-2026",
                "sapUser", "SAPUSER",
                "sapPassword", "Welcome1",
                "restApiKey", "zen-live-key-123");
        return new Catalog(entities,
                Arrays.stream(Capability.values()).map(c -> new Option(c.name(), c.getDescription())).toList(),
                Arrays.stream(SystemType.values()).map(s -> new Option(s.name(), s.getLabel())).toList(),
                Arrays.stream(AuthType.values()).map(a -> new Option(a.name(), a.getLabel())).toList(),
                Arrays.stream(PaginationType.values()).map(p -> new Option(p.name(), p.getLabel())).toList(),
                Arrays.stream(TransformType.values()).map(t -> new Option(t.name(), t.getLabel())).toList(),
                List.of(new Option(SyncMode.FULL.name(), "Full refresh — remove records the system no longer returns"),
                        new Option(SyncMode.UPSERT.name(), "Upsert only — for delta feeds")),
                presets.list(), simulator);
    }

    // ------------------------------------------------------------------ overview

    @GetMapping("/tenants/{tenantId}/integration/overview")
    public List<BindingService.CapabilityStatus> overview(@PathVariable String tenantId) {
        admin.requireTenant(tenantId);
        return bindings.overview(tenantId);
    }

    public record BindRequest(String connectorId) {
    }

    @PutMapping("/tenants/{tenantId}/bindings/{capability}")
    public BindingService.CapabilityStatus bind(@PathVariable String tenantId, @PathVariable Capability capability,
                                                @RequestBody BindRequest request) {
        admin.requireTenant(tenantId);
        return bindings.bind(tenantId, capability, request.connectorId());
    }

    // --------------------------------------------------------------- connections

    @GetMapping("/tenants/{tenantId}/connections")
    public List<Dtos.ConnectionView> connections(@PathVariable String tenantId) {
        return admin.connections(tenantId);
    }

    @PostMapping("/tenants/{tenantId}/connections")
    public Dtos.ConnectionView createConnection(@PathVariable String tenantId, @RequestBody Dtos.ConnectionRequest request) {
        return admin.createConnection(tenantId, request);
    }

    @PostMapping("/tenants/{tenantId}/connections/from-preset")
    public Dtos.ConnectionView fromPreset(@PathVariable String tenantId, @RequestBody Dtos.PresetRequest request) {
        return admin.applyPreset(tenantId, request);
    }

    @GetMapping("/tenants/{tenantId}/connections/{id}")
    public Dtos.ConnectionView connection(@PathVariable String tenantId, @PathVariable String id) {
        return admin.connection(tenantId, id);
    }

    @PutMapping("/tenants/{tenantId}/connections/{id}")
    public Dtos.ConnectionView updateConnection(@PathVariable String tenantId, @PathVariable String id,
                                                @RequestBody Dtos.ConnectionRequest request) {
        return admin.updateConnection(tenantId, id, request);
    }

    @DeleteMapping("/tenants/{tenantId}/connections/{id}")
    public void deleteConnection(@PathVariable String tenantId, @PathVariable String id) {
        admin.deleteConnection(tenantId, id);
    }

    public record TestRequest(String path) {
    }

    @PostMapping("/tenants/{tenantId}/connections/{id}/test")
    public Dtos.TestResult test(@PathVariable String tenantId, @PathVariable String id, @RequestBody(required = false) TestRequest request) {
        return admin.test(tenantId, id, request == null ? null : request.path());
    }

    @GetMapping("/tenants/{tenantId}/connections/{id}/oauth/authorize-url")
    public Map<String, String> authorizeUrl(@PathVariable String tenantId, @PathVariable String id,
                                            @RequestParam(required = false) String redirectBase) {
        return Map.of("url", admin.authorizeUrl(tenantId, id, redirectBase));
    }

    @PostMapping("/tenants/{tenantId}/connections/{id}/oauth/clear")
    public Dtos.ConnectionView clearToken(@PathVariable String tenantId, @PathVariable String id) {
        return admin.clearToken(tenantId, id);
    }

    // ----------------------------------------------------------------- endpoints

    @GetMapping("/tenants/{tenantId}/endpoints")
    public List<Dtos.EndpointView> endpoints(@PathVariable String tenantId, @RequestParam(required = false) String connectionId) {
        return admin.endpoints(tenantId, connectionId);
    }

    @PostMapping("/tenants/{tenantId}/endpoints")
    public Dtos.EndpointView createEndpoint(@PathVariable String tenantId, @RequestBody Dtos.EndpointRequest request) {
        return admin.createEndpoint(tenantId, request);
    }

    @GetMapping("/tenants/{tenantId}/endpoints/{id}")
    public Dtos.EndpointView endpoint(@PathVariable String tenantId, @PathVariable String id) {
        return admin.endpoint(tenantId, id);
    }

    @PutMapping("/tenants/{tenantId}/endpoints/{id}")
    public Dtos.EndpointView updateEndpoint(@PathVariable String tenantId, @PathVariable String id,
                                            @RequestBody Dtos.EndpointRequest request) {
        return admin.updateEndpoint(tenantId, id, request);
    }

    @DeleteMapping("/tenants/{tenantId}/endpoints/{id}")
    public void deleteEndpoint(@PathVariable String tenantId, @PathVariable String id) {
        admin.deleteEndpoint(tenantId, id);
    }

    @PutMapping("/tenants/{tenantId}/endpoints/{id}/mappings")
    public Dtos.EndpointView saveMappings(@PathVariable String tenantId, @PathVariable String id,
                                          @RequestBody List<FieldMapping> mappings) {
        return admin.saveMappings(tenantId, id, mappings);
    }

    public record DiscoverRequest(String sampleJson, String recordsPath) {
    }

    @PostMapping("/tenants/{tenantId}/endpoints/{id}/discover")
    public DiscoveryService.Discovery discover(@PathVariable String tenantId, @PathVariable String id,
                                               @RequestBody(required = false) DiscoverRequest request) {
        admin.requireTenant(tenantId);
        return discovery.discover(tenantId, id, request == null ? null : request.sampleJson(),
                request == null ? null : request.recordsPath());
    }

    @PostMapping("/tenants/{tenantId}/endpoints/{id}/auto-map")
    public List<FieldMapping> autoMap(@PathVariable String tenantId, @PathVariable String id) {
        admin.requireTenant(tenantId);
        return discovery.autoMap(tenantId, id);
    }

    public record PreviewRequest(List<FieldMapping> mappings, Integer limit) {
    }

    @PostMapping("/tenants/{tenantId}/endpoints/{id}/preview")
    public DiscoveryService.Preview preview(@PathVariable String tenantId, @PathVariable String id,
                                            @RequestBody(required = false) PreviewRequest request) {
        admin.requireTenant(tenantId);
        return discovery.preview(tenantId, id, request == null ? null : request.mappings(),
                request == null || request.limit() == null ? 25 : Math.min(200, request.limit()));
    }

    @PostMapping("/tenants/{tenantId}/endpoints/{id}/sync")
    public Dtos.RunView syncEndpoint(@PathVariable String tenantId, @PathVariable String id) {
        admin.requireTenant(tenantId);
        return com.medsetgo.integration.hub.service.RunViews.of(sync.sync(tenantId, id, SyncRun.Trigger.MANUAL));
    }

    @PostMapping("/tenants/{tenantId}/sync-all")
    public List<Dtos.RunView> syncAll(@PathVariable String tenantId) {
        admin.requireTenant(tenantId);
        return sync.syncAll(tenantId, SyncRun.Trigger.MANUAL).stream().map(com.medsetgo.integration.hub.service.RunViews::of).toList();
    }

    public record OutboundTestRequest(JsonNode request, Boolean send) {
    }

    /** Render (and optionally send) an outbound call with a sample request. */
    @PostMapping("/tenants/{tenantId}/endpoints/{id}/outbound-test")
    public OutboundService.OutboundResult outboundTest(@PathVariable String tenantId, @PathVariable String id,
                                                       @RequestBody(required = false) OutboundTestRequest request) {
        admin.requireTenant(tenantId);
        IntegrationEndpoint endpoint = endpointRepository.findByIdAndTenantId(id, tenantId)
                .orElseThrow(() -> new ApiErrors.NotFound("Endpoint not found"));
        if (endpoint.getDirection() != Direction.OUTBOUND) throw new ApiErrors.BadRequest("Not an outbound endpoint");
        JsonNode body = request == null || request.request() == null || request.request().isNull()
                ? samples.sample(tenantId, endpoint.getEntity()) : request.request();
        boolean send = request != null && Boolean.TRUE.equals(request.send());
        OutboundService.OutboundResult result = outbound.execute(tenantId, endpoint, body, SyncRun.Trigger.TEST, !send);
        if (send) discovery.storeOutboundSample(tenantId, id, result.responseBody());
        return result;
    }

    @GetMapping("/tenants/{tenantId}/endpoints/{id}/sample-request")
    public JsonNode sampleRequest(@PathVariable String tenantId, @PathVariable String id) {
        IntegrationEndpoint endpoint = endpointRepository.findByIdAndTenantId(id, tenantId)
                .orElseThrow(() -> new ApiErrors.NotFound("Endpoint not found"));
        return samples.sample(tenantId, endpoint.getEntity());
    }

    // -------------------------------------------------------------- runs & data

    @GetMapping("/tenants/{tenantId}/runs")
    public List<Dtos.RunView> runs(@PathVariable String tenantId, @RequestParam(required = false) String endpointId,
                                   @RequestParam(defaultValue = "50") int limit) {
        return admin.runs(tenantId, endpointId, Math.min(500, Math.max(1, limit)));
    }

    public record MirrorPage(String entity, int total, java.time.Instant syncedAt, List<ObjectNode> records) {
    }

    @GetMapping("/tenants/{tenantId}/mirror/{entity}")
    public MirrorPage mirror(@PathVariable String tenantId, @PathVariable CanonicalEntity entity,
                             @RequestParam(required = false) String q, @RequestParam(defaultValue = "200") int limit) {
        admin.requireTenant(tenantId);
        MirrorStore.Snapshot snapshot = mirror.snapshot(tenantId, entity);
        List<ObjectNode> filtered = snapshot.records().stream()
                .filter(r -> q == null || q.isBlank() || r.toString().toLowerCase().contains(q.toLowerCase()))
                .toList();
        return new MirrorPage(entity.name(), filtered.size(), snapshot.syncedAt(),
                filtered.subList(0, Math.min(filtered.size(), Math.max(1, Math.min(limit, 1000)))));
    }
}
