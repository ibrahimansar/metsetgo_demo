package com.medsetgo.integration.hub.service;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.medsetgo.api.error.ApiErrors;
import com.medsetgo.integration.hub.engine.JsonPaths;
import com.medsetgo.integration.hub.engine.MappingEngine;
import com.medsetgo.integration.hub.engine.TemplateEngine;
import com.medsetgo.integration.hub.http.ConnectorHttpClient;
import com.medsetgo.integration.hub.http.HttpCall;
import com.medsetgo.integration.hub.http.HttpResult;
import com.medsetgo.integration.hub.model.CanonicalEntity;
import com.medsetgo.integration.hub.model.Direction;
import com.medsetgo.integration.hub.model.IntegrationConnection;
import com.medsetgo.integration.hub.model.IntegrationEndpoint;
import com.medsetgo.integration.hub.model.SyncRun;
import com.medsetgo.integration.hub.repo.ConnectionRepository;
import com.medsetgo.integration.hub.repo.EndpointRepository;
import com.medsetgo.integration.hub.repo.SyncRunRepository;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.support.TransactionTemplate;

import java.math.BigDecimal;
import java.util.Map;

/**
 * Sends one of our commands into the customer's system: render the body
 * template from our request, post it, detect errors, and read the document
 * number back through the endpoint's response mapping. Never throws for a
 * remote failure — the caller decides what a rejection means for the case.
 */
@Service
public class OutboundService {

    private final EndpointRepository endpoints;
    private final ConnectionRepository connections;
    private final SyncRunRepository runs;
    private final ConnectorHttpClient http;
    private final EndpointExecutor executor;
    private final ObjectMapper mapper;
    private final TransactionTemplate newTx;

    public OutboundService(EndpointRepository endpoints, ConnectionRepository connections, SyncRunRepository runs,
                           ConnectorHttpClient http, EndpointExecutor executor, ObjectMapper mapper,
                           PlatformTransactionManager txManager) {
        this.endpoints = endpoints;
        this.connections = connections;
        this.runs = runs;
        this.http = http;
        this.executor = executor;
        this.mapper = mapper;
        this.newTx = new TransactionTemplate(txManager);
        this.newTx.setPropagationBehavior(TransactionDefinition.PROPAGATION_REQUIRES_NEW);
    }

    public record OutboundResult(
            boolean success,
            boolean dryRun,
            String documentNumber,
            String message,
            BigDecimal totalAmount,
            String currency,
            String method,
            String url,
            String requestBody,
            Integer httpStatus,
            String responseBody,
            String runId
    ) {
    }

    public IntegrationEndpoint activeEndpoint(String tenantId, CanonicalEntity entity) {
        return endpoints.findByTenantIdAndEntityAndEnabledTrue(tenantId, entity).stream()
                .filter(e -> e.getDirection() == Direction.OUTBOUND)
                .findFirst()
                .orElseThrow(() -> new IllegalStateException(
                        "No enabled outbound endpoint for %s is configured for this customer".formatted(entity.getLabel().toLowerCase())));
    }

    public OutboundResult send(String tenantId, CanonicalEntity entity, Object request, SyncRun.Trigger trigger) {
        return execute(tenantId, activeEndpoint(tenantId, entity), request, trigger, false);
    }

    public OutboundResult execute(String tenantId, IntegrationEndpoint endpoint, Object request, SyncRun.Trigger trigger, boolean dryRun) {
        IntegrationConnection connection = connections.findByIdAndTenantId(endpoint.getConnectionId(), tenantId)
                .orElseThrow(() -> new ApiErrors.NotFound("Connection not found"));
        JsonNode context = mapper.valueToTree(request);
        TemplateEngine.Scope scope = TemplateEngine.Scope.of(context);

        String path = TemplateEngine.renderString(endpoint.getPath(), scope);
        Map<String, String> query = executor.render(endpoint.getQueryParamsJson(), scope);
        Map<String, String> headers = executor.render(endpoint.getHeadersJson(), scope);
        String body = endpoint.getRequestBodyTemplate() == null || endpoint.getRequestBodyTemplate().isBlank()
                ? context.toString()
                : TemplateEngine.renderJson(executor.parse(endpoint.getRequestBodyTemplate(), "request body template"), scope).toString();
        String url = ConnectorHttpClient.buildUrl(connection.getBaseUrl(), path, query);

        if (dryRun) {
            return new OutboundResult(true, true, null, "Rendered only, nothing was sent", null, null,
                    endpoint.getMethod(), url, pretty(body), null, null, null);
        }

        SyncRun run = new SyncRun(tenantId, endpoint, trigger);
        run.addRequest();
        run.setRequestSnippet(truncate(endpoint.getMethod() + " " + url + "\n" + pretty(body), 7900));
        HttpResult result = null;
        OutboundResult outcome;
        try {
            if (!connection.isEnabled()) throw new ApiErrors.BadRequest("Connection '%s' is disabled".formatted(connection.getName()));
            result = http.open(connection).execute(new HttpCall(endpoint.getMethod(), path, query, headers, body));
            run.setResponseSnippet(truncate("HTTP " + result.status() + "\n" + result.bodySnippet(7000), 7900));
            JsonNode json = executor.requireJson(result);
            var errors = EndpointExecutor.detectErrors(endpoint, json);
            if (!errors.isEmpty()) throw new ApiErrors.Upstream(String.join("; ", errors));

            JsonNode root = endpoint.getRecordsPath() == null || endpoint.getRecordsPath().isBlank()
                    ? json : JsonPaths.read(json, endpoint.getRecordsPath());
            if (root.isArray()) root = root.isEmpty() ? mapper.createObjectNode() : root.get(0);
            MappingEngine.MappedRecord mapped = MappingEngine.map(root, context, endpoint.getEntity(), endpoint.getMappings());
            if (!mapped.valid()) {
                throw new ApiErrors.Upstream("The response could not be read: " + String.join("; ", mapped.errors()));
            }
            JsonNode d = mapped.data();
            String doc = d.path("documentNumber").asText(null);
            String msg = d.hasNonNull("message") ? d.get("message").asText() : "Accepted as document " + doc;
            BigDecimal total = d.hasNonNull("totalAmount") ? d.get("totalAmount").decimalValue() : null;
            String currency = d.hasNonNull("currency") ? d.get("currency").asText() : null;
            outcome = new OutboundResult(true, false, doc, msg, total, currency, endpoint.getMethod(), url, pretty(body),
                    result.status(), result.body(), run.getId());
            run.setUpserted(1);
            run.finish(SyncRun.Status.SUCCESS, "Document " + doc);
        } catch (RuntimeException e) {
            String msg = e.getMessage() == null ? e.getClass().getSimpleName() : e.getMessage();
            run.setFailed(1);
            run.finish(SyncRun.Status.FAILED, truncate(msg, 1900));
            outcome = new OutboundResult(false, false, null, msg, null, null, endpoint.getMethod(), url, pretty(body),
                    result == null ? null : result.status(), result == null ? null : result.body(), run.getId());
        }
        // Its own transaction: when the case rolls back because we were rejected, the audit record must survive.
        newTx.executeWithoutResult(tx -> runs.save(run));
        return outcome;
    }

    private String pretty(String json) {
        try {
            return mapper.writerWithDefaultPrettyPrinter().writeValueAsString(mapper.readTree(json));
        } catch (Exception e) {
            return json;
        }
    }

    private static String truncate(String s, int max) {
        return s == null || s.length() <= max ? s : s.substring(0, max) + "…";
    }
}
