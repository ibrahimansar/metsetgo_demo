package com.medsetgo.integration.hub.service;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.medsetgo.integration.hub.model.CanonicalEntity;
import com.medsetgo.integration.hub.model.MirrorRecord;
import com.medsetgo.integration.hub.repo.MirrorRecordRepository;
import org.springframework.stereotype.Component;

import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Read side of the mirror: canonical records per customer and entity, cached
 * until the next sync touches that customer. The configured adapters read
 * through here, so a booking screen never waits on the customer's ERP.
 */
@Component
public class MirrorStore {

    private final MirrorRecordRepository records;
    private final ObjectMapper mapper;
    private final Map<String, Snapshot> cache = new ConcurrentHashMap<>();

    public record Snapshot(List<ObjectNode> records, Instant syncedAt) {
    }

    public MirrorStore(MirrorRecordRepository records, ObjectMapper mapper) {
        this.records = records;
        this.mapper = mapper;
    }

    public List<ObjectNode> list(String tenantId, CanonicalEntity entity) {
        return snapshot(tenantId, entity).records();
    }

    public Snapshot snapshot(String tenantId, CanonicalEntity entity) {
        return cache.computeIfAbsent(tenantId + "|" + entity.name(), k -> load(tenantId, entity));
    }

    public void invalidate(String tenantId) {
        cache.keySet().removeIf(k -> k.startsWith(tenantId + "|"));
    }

    private Snapshot load(String tenantId, CanonicalEntity entity) {
        List<MirrorRecord> rows = records.findByTenantIdAndEntityOrderByExternalIdAsc(tenantId, entity);
        Instant latest = rows.stream().map(MirrorRecord::getSyncedAt).filter(java.util.Objects::nonNull)
                .max(Instant::compareTo).orElse(null);
        List<ObjectNode> parsed = rows.stream().map(r -> {
            try {
                return (ObjectNode) mapper.readTree(r.getDataJson());
            } catch (Exception e) {
                throw new IllegalStateException("Corrupt mirror record " + r.getId(), e);
            }
        }).toList();
        return new Snapshot(parsed, latest);
    }
}
