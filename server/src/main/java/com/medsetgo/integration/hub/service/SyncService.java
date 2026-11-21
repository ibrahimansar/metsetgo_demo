package com.medsetgo.integration.hub.service;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.medsetgo.api.error.ApiErrors;
import com.medsetgo.integration.hub.engine.MappingEngine;
import com.medsetgo.integration.hub.model.CanonicalEntity;
import com.medsetgo.integration.hub.model.Direction;
import com.medsetgo.integration.hub.model.IntegrationConnection;
import com.medsetgo.integration.hub.model.IntegrationEndpoint;
import com.medsetgo.integration.hub.model.MirrorRecord;
import com.medsetgo.integration.hub.model.SyncMode;
import com.medsetgo.integration.hub.model.SyncRun;
import com.medsetgo.integration.hub.repo.ConnectionRepository;
import com.medsetgo.integration.hub.repo.EndpointRepository;
import com.medsetgo.integration.hub.repo.MirrorRecordRepository;
import com.medsetgo.integration.hub.repo.SyncRunRepository;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.support.TransactionTemplate;

import java.time.Instant;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Pulls an inbound endpoint into the mirror: fetch every page, map every
 * record, upsert the valid ones, and (in FULL mode) drop what the system no
 * longer returns. Every run is recorded with counts and the first errors.
 */
@Service
public class SyncService {

    private static final Logger log = LoggerFactory.getLogger(SyncService.class);
    private static final int MAX_LOGGED_ERRORS = 50;

    private final EndpointRepository endpoints;
    private final ConnectionRepository connections;
    private final MirrorRecordRepository mirrorRecords;
    private final SyncRunRepository runs;
    private final EndpointExecutor executor;
    private final MirrorStore mirror;
    private final ObjectMapper mapper;
    private final TransactionTemplate newTx;
    private final Set<String> running = ConcurrentHashMap.newKeySet();
    private final com.medsetgo.notify.NotificationService notify;

    public SyncService(EndpointRepository endpoints, ConnectionRepository connections, MirrorRecordRepository mirrorRecords,
                       SyncRunRepository runs, EndpointExecutor executor, MirrorStore mirror, ObjectMapper mapper,
                       PlatformTransactionManager txManager,
                       @org.springframework.context.annotation.Lazy com.medsetgo.notify.NotificationService notify) {
        this.notify = notify;
        this.endpoints = endpoints;
        this.connections = connections;
        this.mirrorRecords = mirrorRecords;
        this.runs = runs;
        this.executor = executor;
        this.mirror = mirror;
        this.mapper = mapper;
        this.newTx = new TransactionTemplate(txManager);
        this.newTx.setPropagationBehavior(TransactionDefinition.PROPAGATION_REQUIRES_NEW);
    }

    public SyncRun sync(String tenantId, String endpointId, SyncRun.Trigger trigger) {
        IntegrationEndpoint endpoint = endpoints.findByIdAndTenantId(endpointId, tenantId)
                .orElseThrow(() -> new ApiErrors.NotFound("Endpoint not found"));
        if (endpoint.getDirection() != Direction.INBOUND) {
            throw new ApiErrors.BadRequest("Only inbound endpoints sync; outbound ones run when the workflow posts");
        }
        if (!running.add(endpointId)) {
            throw new IllegalStateException("A sync of '%s' is already running".formatted(endpoint.getName()));
        }
        try {
            return doSync(tenantId, endpoint, trigger);
        } finally {
            running.remove(endpointId);
        }
    }

    /** Every enabled inbound endpoint, parents before the endpoints that fan out over them. */
    public List<SyncRun> syncAll(String tenantId, SyncRun.Trigger trigger) {
        List<SyncRun> results = new ArrayList<>();
        List<IntegrationEndpoint> all = endpoints.findByTenantIdOrderByNameAsc(tenantId);
        for (CanonicalEntity entity : CanonicalEntity.inboundInSyncOrder()) {
            for (IntegrationEndpoint e : all) {
                if (e.getEntity() == entity && e.isEnabled() && e.getDirection() == Direction.INBOUND) {
                    try {
                        results.add(sync(tenantId, e.getId(), trigger));
                    } catch (RuntimeException ex) {
                        log.warn("Sync of {} skipped: {}", e.getName(), ex.getMessage());
                    }
                }
            }
        }
        return results;
    }

    private SyncRun doSync(String tenantId, IntegrationEndpoint endpoint, SyncRun.Trigger trigger) {
        SyncRun run = runs.save(new SyncRun(tenantId, endpoint, trigger));
        Map<String, ObjectNode> valid = new LinkedHashMap<>();
        ArrayNode errors = mapper.createArrayNode();
        int[] fetched = {0};
        int[] failed = {0};
        SyncRun.Status status;
        String message;
        try {
            IntegrationConnection connection = connections.findByIdAndTenantId(endpoint.getConnectionId(), tenantId)
                    .orElseThrow(() -> new ApiErrors.NotFound("Connection not found"));
            if (!connection.isEnabled()) throw new ApiErrors.BadRequest("Connection '%s' is disabled".formatted(connection.getName()));

            List<JsonNode> contexts = contexts(tenantId, endpoint);
            List<String> warnings = executor.fetch(connection, endpoint, contexts, 0, page -> {
                run.addRequest();
                if (run.getRequests() == 1) {
                    run.setRequestSnippet(page.http().method() + " " + page.http().url());
                    run.setResponseSnippet("HTTP " + page.http().status() + "\n" + page.http().bodySnippet(4000));
                }
                for (JsonNode record : page.records()) {
                    int index = fetched[0]++;
                    MappingEngine.MappedRecord mapped = MappingEngine.map(record, page.context(), endpoint.getEntity(), endpoint.getMappings());
                    if (mapped.valid()) {
                        valid.put(mapped.externalId(), mapped.data());
                    } else {
                        failed[0]++;
                        if (errors.size() < MAX_LOGGED_ERRORS) {
                            ObjectNode e = errors.addObject();
                            e.put("index", index);
                            e.put("externalId", mapped.externalId());
                            mapped.errors().forEach(e.withArray("errors")::add);
                        }
                    }
                }
            });

            boolean emptyFullRefresh = fetched[0] == 0 && endpoint.getSyncMode() == SyncMode.FULL;
            int[] counts = newTx.execute(tx -> persist(tenantId, endpoint, valid, !emptyFullRefresh));
            run.setUpserted(counts[0]);
            run.setRemoved(counts[1]);

            List<String> notes = new ArrayList<>(warnings);
            if (emptyFullRefresh && counts[2] > 0) {
                notes.add("The system returned no records, so the %d already mirrored were kept rather than wiped".formatted(counts[2]));
            }
            if (failed[0] > 0 && valid.isEmpty()) status = SyncRun.Status.FAILED;
            else if (failed[0] > 0 || !notes.isEmpty()) status = SyncRun.Status.PARTIAL;
            else status = SyncRun.Status.SUCCESS;
            message = "Fetched %d, saved %d, removed %d, rejected %d".formatted(fetched[0], counts[0], counts[1], failed[0]);
            if (!notes.isEmpty()) message += ". " + String.join(". ", notes);
        } catch (RuntimeException e) {
            status = SyncRun.Status.FAILED;
            message = e.getMessage() == null ? e.getClass().getSimpleName() : e.getMessage();
            log.warn("Sync of {} for {} failed: {}", endpoint.getName(), tenantId, message);
        }

        run.setFetched(fetched[0]);
        run.setFailed(failed[0]);
        run.setErrorsJson(errors.isEmpty() ? null : errors.toString());
        run.finish(status, message);
        SyncRun.Status finalStatus = status;
        String finalMessage = message;
        newTx.executeWithoutResult(tx -> {
            runs.save(run);
            endpoints.findById(endpoint.getId()).ifPresent(e -> {
                e.setLastSyncAt(run.getFinishedAt());
                e.setLastSyncStatus(finalStatus.name());
                e.setLastSyncMessage(finalMessage.length() > 1900 ? finalMessage.substring(0, 1900) : finalMessage);
                endpoints.save(e);
            });
        });
        mirror.invalidate(tenantId);
        if (finalStatus == SyncRun.Status.FAILED && trigger != SyncRun.Trigger.TEST) {
            try {
                notify.send(null, notify.platformAdmins(), com.medsetgo.notify.NotificationService.Draft.of(
                                com.medsetgo.notify.NotificationCategory.INTEGRATION, com.medsetgo.notify.Severity.WARNING,
                                "Sync failed for %s: %s".formatted(tenantId, endpoint.getName()),
                                finalMessage.length() > 400 ? finalMessage.substring(0, 400) + "…" : finalMessage,
                                "/admin/customers/%s/runs".formatted(tenantId))
                        .dedupe("sync-failed:%s:%s".formatted(endpoint.getId(), java.time.Instant.now().truncatedTo(java.time.temporal.ChronoUnit.HOURS))));
            } catch (RuntimeException ignored) {
                // Telling someone about a failure must not become a second failure.
            }
        }
        return run;
    }

    List<JsonNode> contexts(String tenantId, IntegrationEndpoint endpoint) {
        if (endpoint.getFanOutEntity() == null) return Collections.singletonList(null);
        List<JsonNode> parents = new ArrayList<>(mirror.list(tenantId, endpoint.getFanOutEntity()));
        if (parents.isEmpty()) {
            throw new ApiErrors.BadRequest("This endpoint runs once per %s record and none are mirrored yet — sync %s first"
                    .formatted(endpoint.getFanOutEntity().getLabel().toLowerCase(), endpoint.getFanOutEntity().getLabel().toLowerCase()));
        }
        return parents;
    }

    /** @return {saved, removed, previously mirrored by this endpoint} */
    private int[] persist(String tenantId, IntegrationEndpoint endpoint, Map<String, ObjectNode> valid, boolean allowRemoval) {
        CanonicalEntity entity = endpoint.getEntity();
        Map<String, MirrorRecord> existing = new HashMap<>();
        for (MirrorRecord r : mirrorRecords.findByTenantIdAndEntityOrderByExternalIdAsc(tenantId, entity)) {
            existing.put(r.getExternalId(), r);
        }
        int previouslyOwned = (int) existing.values().stream().filter(r -> endpoint.getId().equals(r.getEndpointId())).count();
        Instant now = Instant.now();
        List<MirrorRecord> toSave = new ArrayList<>();
        valid.forEach((id, data) -> {
            MirrorRecord r = existing.getOrDefault(id, new MirrorRecord(tenantId, entity, id));
            r.setEndpointId(endpoint.getId());
            r.setDataJson(data.toString());
            r.setSyncedAt(now);
            toSave.add(r);
        });
        mirrorRecords.saveAll(toSave);

        int removed = 0;
        if (endpoint.getSyncMode() == SyncMode.FULL && allowRemoval) {
            List<MirrorRecord> stale = existing.values().stream()
                    .filter(r -> endpoint.getId().equals(r.getEndpointId()) && !valid.containsKey(r.getExternalId()))
                    .toList();
            mirrorRecords.deleteAll(stale);
            removed = stale.size();
        }
        return new int[]{toSave.size(), removed, previouslyOwned};
    }
}
