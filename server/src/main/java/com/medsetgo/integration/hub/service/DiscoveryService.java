package com.medsetgo.integration.hub.service;

import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.medsetgo.api.error.ApiErrors;
import com.medsetgo.integration.hub.engine.AutoMapper;
import com.medsetgo.integration.hub.engine.JsonPaths;
import com.medsetgo.integration.hub.engine.MappingEngine;
import com.medsetgo.integration.hub.engine.SchemaInference;
import com.medsetgo.integration.hub.model.Direction;
import com.medsetgo.integration.hub.model.FieldDef;
import com.medsetgo.integration.hub.model.FieldMapping;
import com.medsetgo.integration.hub.model.IntegrationConnection;
import com.medsetgo.integration.hub.model.IntegrationEndpoint;
import com.medsetgo.integration.hub.repo.ConnectionRepository;
import com.medsetgo.integration.hub.repo.EndpointRepository;
import org.springframework.stereotype.Service;

import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.stream.Collectors;

/**
 * "Fetch schema": calls the endpoint (or takes a pasted sample), finds where
 * the records are, infers the source fields, and proposes a mapping. Preview
 * then runs a mapping over the sample so the admin sees exactly what would be
 * mirrored — and what would be rejected and why — before anything is saved.
 */
@Service
public class DiscoveryService {

    private static final int SAMPLE_LIMIT = 200_000;
    private static final int RAW_PREVIEW_LIMIT = 30_000;
    private static final int DISCOVERY_PAGES = 3;

    private final EndpointRepository endpoints;
    private final ConnectionRepository connections;
    private final EndpointExecutor executor;
    private final SyncService sync;
    private final ObjectMapper mapper;

    public DiscoveryService(EndpointRepository endpoints, ConnectionRepository connections, EndpointExecutor executor,
                            SyncService sync, ObjectMapper mapper) {
        this.endpoints = endpoints;
        this.connections = connections;
        this.executor = executor;
        this.sync = sync;
        this.mapper = mapper;
    }

    public record Discovery(
            String source,
            String url,
            Integer httpStatus,
            Long durationMs,
            String recordsPath,
            List<SchemaInference.RecordArray> recordArrays,
            int recordCount,
            int pages,
            List<SchemaInference.SourceField> fields,
            List<FieldMapping> suggestions,
            String rawSample,
            JsonNode context,
            List<String> warnings
    ) {
    }

    public record PreviewRow(int index, String externalId, JsonNode source, JsonNode output, List<String> errors) {
    }

    public record Preview(int total, int valid, int invalid, List<String> unmappedRequired, List<PreviewRow> rows,
                          JsonNode context) {
    }

    public Discovery discover(String tenantId, String endpointId, String pastedSample, String recordsPathOverride) {
        IntegrationEndpoint endpoint = endpoint(tenantId, endpointId);
        JsonNode json;
        String source;
        String url = null;
        Integer status = null;
        Long duration = null;
        JsonNode context = null;
        List<JsonNode> laterPages = List.of();
        int pageCount = 1;
        List<String> warnings = new ArrayList<>();

        if (pastedSample != null && !pastedSample.isBlank()) {
            json = executor.parse(pastedSample, "pasted sample");
            source = "pasted";
        } else {
            if (endpoint.getDirection() == Direction.OUTBOUND) {
                throw new ApiErrors.BadRequest("Outbound endpoints are discovered from a response: paste a sample response, or use Send test");
            }
            IntegrationConnection connection = connection(tenantId, endpoint);
            List<JsonNode> contexts = sync.contexts(tenantId, endpoint);
            List<EndpointExecutor.Page> pages = new ArrayList<>();
            // A few pages, not one: values that only show up later (a third partner role on
            // page two) must still reach inference and the suggested value maps.
            executor.fetch(connection, endpoint, contexts.subList(0, 1), DISCOVERY_PAGES, pages::add);
            json = pages.get(0).json();
            laterPages = pages.subList(1, pages.size()).stream().map(EndpointExecutor.Page::json).toList();
            context = pages.get(0).context();
            source = "live";
            url = pages.get(0).http().url();
            status = pages.get(0).http().status();
            duration = pages.stream().mapToLong(p -> p.http().durationMs()).sum();
            pageCount = pages.size();
        }

        String recordsPath = recordsPathOverride != null ? recordsPathOverride
                : endpoint.getRecordsPath() != null && !endpoint.getRecordsPath().isBlank()
                        && !JsonPaths.records(json, endpoint.getRecordsPath()).isEmpty()
                        ? endpoint.getRecordsPath()
                        : endpoint.getDirection() == Direction.OUTBOUND ? "" : SchemaInference.guessRecordsPath(json);
        List<JsonNode> records = new ArrayList<>(JsonPaths.records(json, recordsPath));
        for (JsonNode page : laterPages) records.addAll(JsonPaths.records(page, recordsPath));
        if (records.isEmpty()) {
            warnings.add(recordsPath.isEmpty()
                    ? "No records found at the root of the response"
                    : "No records found at '" + recordsPath + "'");
        }
        List<SchemaInference.SourceField> fields = SchemaInference.fields(records, 50);
        List<FieldMapping> suggestions = AutoMapper.suggest(endpoint.getEntity(), fields, records, endpoint.getFanOutEntity() != null);

        String compact = json.toString();
        endpoint.setSampleJson(compact.length() > SAMPLE_LIMIT ? null : compact);
        if (compact.length() > SAMPLE_LIMIT) warnings.add("Sample too large to keep for preview; preview will fetch live");
        endpoint.setDiscoveredSchemaJson(writeJson(fields));
        endpoint.setDiscoveredAt(Instant.now());
        if (endpoint.getRecordsPath() == null || endpoint.getRecordsPath().isBlank() || recordsPathOverride != null) {
            endpoint.setRecordsPath(recordsPath);
        }
        endpoint.touch();
        endpoints.save(endpoint);

        return new Discovery(source, url, status, duration, recordsPath, SchemaInference.recordArrays(json), records.size(),
                pageCount, fields, suggestions, pretty(json), context, warnings);
    }

    public List<FieldMapping> autoMap(String tenantId, String endpointId) {
        IntegrationEndpoint endpoint = endpoint(tenantId, endpointId);
        JsonNode sample = sample(tenantId, endpoint);
        List<JsonNode> records = JsonPaths.records(sample, endpoint.getRecordsPath());
        return AutoMapper.suggest(endpoint.getEntity(), SchemaInference.fields(records, 50), records, endpoint.getFanOutEntity() != null);
    }

    public Preview preview(String tenantId, String endpointId, List<FieldMapping> mappingsOverride, int limit) {
        IntegrationEndpoint endpoint = endpoint(tenantId, endpointId);
        List<FieldMapping> mappings = mappingsOverride != null ? mappingsOverride : endpoint.getMappings();
        JsonNode sample = sample(tenantId, endpoint);
        JsonNode context = null;
        if (endpoint.getFanOutEntity() != null) {
            List<JsonNode> parents = sync.contexts(tenantId, endpoint);
            context = parents.get(0);
        }
        List<JsonNode> records;
        if (endpoint.getDirection() == Direction.OUTBOUND) {
            JsonNode root = endpoint.getRecordsPath() == null || endpoint.getRecordsPath().isBlank()
                    ? sample : JsonPaths.read(sample, endpoint.getRecordsPath());
            records = root.isArray() ? List.of(root.isEmpty() ? mapper.createObjectNode() : root.get(0)) : List.of(root);
        } else {
            records = EndpointExecutor.filter(endpoint, JsonPaths.records(sample, endpoint.getRecordsPath()));
        }

        List<PreviewRow> rows = new ArrayList<>();
        int valid = 0;
        for (int i = 0; i < records.size(); i++) {
            MappingEngine.MappedRecord m = MappingEngine.map(records.get(i), context, endpoint.getEntity(), mappings);
            if (m.valid()) valid++;
            if (rows.size() < limit) rows.add(new PreviewRow(i, m.externalId(), records.get(i), m.data(), m.errors()));
        }
        Set<String> mapped = mappings.stream().map(FieldMapping::getTargetField).collect(Collectors.toSet());
        List<String> unmappedRequired = endpoint.getEntity().getFields().stream()
                .filter(f -> f.required() && !mapped.contains(f.name()) && f.defaultValue() == null)
                .map(FieldDef::name).toList();
        return new Preview(records.size(), valid, records.size() - valid, unmappedRequired, rows, context);
    }

    private JsonNode sample(String tenantId, IntegrationEndpoint endpoint) {
        if (endpoint.getSampleJson() != null) {
            return executor.parse(endpoint.getSampleJson(), "stored sample");
        }
        if (endpoint.getDirection() == Direction.OUTBOUND) {
            throw new ApiErrors.BadRequest("No sample response yet: paste one under Fetch schema, or use Send test");
        }
        IntegrationConnection connection = connection(tenantId, endpoint);
        JsonNode[] captured = new JsonNode[1];
        executor.fetch(connection, endpoint, sync.contexts(tenantId, endpoint).subList(0, 1), 1, p -> captured[0] = p.json());
        return captured[0];
    }

    /** Keep a response from an outbound test as the sample, so its fields can be mapped. */
    public void storeOutboundSample(String tenantId, String endpointId, String responseBody) {
        if (responseBody == null || responseBody.isBlank()) return;
        IntegrationEndpoint endpoint = endpoint(tenantId, endpointId);
        try {
            JsonNode json = mapper.readTree(responseBody);
            endpoint.setSampleJson(json.toString());
            endpoint.setDiscoveredSchemaJson(writeJson(SchemaInference.fields(List.of(json), 1)));
            endpoint.setDiscoveredAt(Instant.now());
            endpoints.save(endpoint);
        } catch (Exception ignored) {
            // A non-JSON response is reported by the test itself.
        }
    }

    public List<SchemaInference.SourceField> storedFields(IntegrationEndpoint endpoint) {
        if (endpoint.getDiscoveredSchemaJson() == null) return List.of();
        try {
            return mapper.readValue(endpoint.getDiscoveredSchemaJson(), new TypeReference<>() {});
        } catch (Exception e) {
            return List.of();
        }
    }

    private IntegrationEndpoint endpoint(String tenantId, String endpointId) {
        return endpoints.findByIdAndTenantId(endpointId, tenantId).orElseThrow(() -> new ApiErrors.NotFound("Endpoint not found"));
    }

    private IntegrationConnection connection(String tenantId, IntegrationEndpoint endpoint) {
        return connections.findByIdAndTenantId(endpoint.getConnectionId(), tenantId)
                .orElseThrow(() -> new ApiErrors.NotFound("Connection not found"));
    }

    private String pretty(JsonNode json) {
        try {
            String s = mapper.writerWithDefaultPrettyPrinter().writeValueAsString(json);
            return s.length() > RAW_PREVIEW_LIMIT ? s.substring(0, RAW_PREVIEW_LIMIT) + "\n… (truncated)" : s;
        } catch (Exception e) {
            return json.toString();
        }
    }

    private String writeJson(Object o) {
        try {
            return mapper.writeValueAsString(o);
        } catch (Exception e) {
            throw new IllegalStateException(e);
        }
    }
}
