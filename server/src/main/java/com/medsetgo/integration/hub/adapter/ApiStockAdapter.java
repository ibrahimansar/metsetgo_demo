package com.medsetgo.integration.hub.adapter;

import com.medsetgo.integration.Capability;
import com.medsetgo.integration.hub.model.CanonicalEntity;
import com.medsetgo.integration.hub.service.MirrorStore;
import com.medsetgo.integration.model.StockSnapshot;
import com.medsetgo.integration.port.StockPort;
import com.medsetgo.tenant.TenantContext;
import org.springframework.stereotype.Component;

import java.time.Instant;
import java.util.List;
import java.util.Optional;

@Component
public class ApiStockAdapter implements StockPort {

    private final MirrorStore mirror;

    public ApiStockAdapter(MirrorStore mirror) {
        this.mirror = mirror;
    }

    @Override public Capability capability() { return Capability.STOCK; }
    @Override public String connectorId() { return ApiConnector.ID; }
    @Override public String connectorLabel() { return ApiConnector.LABEL; }

    @Override
    public List<StockSnapshot> stock() {
        MirrorStore.Snapshot snapshot = mirror.snapshot(TenantContext.current(), CanonicalEntity.STOCK);
        Instant at = snapshot.syncedAt() == null ? Instant.now() : snapshot.syncedAt();
        return snapshot.records().stream()
                .map(n -> new StockSnapshot(n.path("materialId").asText(), n.path("plant").asText(),
                        n.path("quantityOnHand").asInt(), n.path("quantityBlocked").asInt(0), at))
                .toList();
    }

    /** A material can sit in several plants; availability is the sum. */
    @Override
    public Optional<StockSnapshot> forMaterial(String materialId) {
        List<StockSnapshot> rows = stock().stream().filter(s -> s.materialId().equals(materialId)).toList();
        if (rows.isEmpty()) return Optional.empty();
        if (rows.size() == 1) return Optional.of(rows.get(0));
        return Optional.of(new StockSnapshot(materialId, "ALL",
                rows.stream().mapToInt(StockSnapshot::quantityOnHand).sum(),
                rows.stream().mapToInt(StockSnapshot::quantityBlocked).sum(),
                rows.get(0).mirroredAt()));
    }
}
