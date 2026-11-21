package com.medsetgo.integration.hub.service;

import com.medsetgo.api.error.ApiErrors;
import com.medsetgo.integration.Capability;
import com.medsetgo.integration.hub.adapter.ApiConnector;
import com.medsetgo.integration.hub.model.CanonicalEntity;
import com.medsetgo.integration.hub.model.CapabilityBinding;
import com.medsetgo.integration.hub.model.Direction;
import com.medsetgo.integration.hub.model.IntegrationEndpoint;
import com.medsetgo.integration.hub.repo.CapabilityBindingRepository;
import com.medsetgo.integration.hub.repo.EndpointRepository;
import com.medsetgo.integration.hub.repo.MirrorRecordRepository;
import com.medsetgo.integration.registry.AdapterRegistry;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

/**
 * Which connector serves each capability for a customer, and whether the
 * configured API is ready to take over. Switching a capability to "api" is
 * refused until every entity it needs has an enabled endpoint with data, so a
 * half-built integration can never empty a customer's booking screen.
 */
@Service
public class BindingService {

    private final CapabilityBindingRepository bindings;
    private final EndpointRepository endpoints;
    private final MirrorRecordRepository mirror;
    private final AdapterRegistry registry;
    private final com.medsetgo.audit.AuditService audit;

    public BindingService(CapabilityBindingRepository bindings, EndpointRepository endpoints,
                          MirrorRecordRepository mirror, AdapterRegistry registry, com.medsetgo.audit.AuditService audit) {
        this.audit = audit;
        this.bindings = bindings;
        this.endpoints = endpoints;
        this.mirror = mirror;
        this.registry = registry;
    }

    public record EntityStatus(
            String entity,
            String label,
            String description,
            Direction direction,
            boolean required,
            int endpoints,
            int enabledEndpoints,
            long mirroredRecords,
            Instant lastSyncAt,
            String lastSyncStatus
    ) {
    }

    public record CapabilityStatus(
            String capability,
            String description,
            String activeConnector,
            String activeConnectorLabel,
            List<String> availableConnectors,
            boolean apiReady,
            List<String> apiIssues,
            List<EntityStatus> entities
    ) {
    }

    public static List<CanonicalEntity> entitiesFor(Capability capability) {
        return Arrays.stream(CanonicalEntity.values()).filter(e -> e.getCapability() == capability).toList();
    }

    /** BOM lines are wanted but a catalogue without them still works: trays just have nothing to pick. */
    static boolean required(CanonicalEntity entity) {
        return entity != CanonicalEntity.KIT_BOM_LINE;
    }

    public List<CapabilityStatus> overview(String tenantId) {
        List<IntegrationEndpoint> all = endpoints.findByTenantIdOrderByNameAsc(tenantId);
        return Arrays.stream(Capability.values()).map(cap -> {
            List<EntityStatus> entities = entitiesFor(cap).stream().map(entity -> {
                List<IntegrationEndpoint> forEntity = all.stream().filter(e -> e.getEntity() == entity).toList();
                IntegrationEndpoint latest = forEntity.stream()
                        .filter(e -> e.getLastSyncAt() != null)
                        .max((a, b) -> a.getLastSyncAt().compareTo(b.getLastSyncAt()))
                        .orElse(null);
                return new EntityStatus(entity.name(), entity.getLabel(), entity.getDescription(), entity.getDirection(),
                        required(entity), forEntity.size(), (int) forEntity.stream().filter(IntegrationEndpoint::isEnabled).count(),
                        entity.getDirection() == Direction.INBOUND ? mirror.countByTenantIdAndEntity(tenantId, entity) : 0,
                        latest == null ? null : latest.getLastSyncAt(), latest == null ? null : latest.getLastSyncStatus());
            }).toList();
            List<String> issues = issues(entities);
            String active = registry.activeConnector(tenantId, cap);
            return new CapabilityStatus(cap.name(), cap.getDescription(), active, registry.labelFor(cap, active),
                    registry.connectorsFor(cap), issues.isEmpty(), issues, entities);
        }).toList();
    }

    private static List<String> issues(List<EntityStatus> entities) {
        List<String> issues = new ArrayList<>();
        for (EntityStatus s : entities) {
            if (!s.required()) continue;
            if (s.enabledEndpoints() == 0) {
                issues.add("No enabled endpoint for " + s.label().toLowerCase());
            } else if (s.direction() == Direction.INBOUND && s.mirroredRecords() == 0) {
                issues.add(s.label() + " has no mirrored records yet — run a sync");
            }
        }
        return issues;
    }

    @Transactional
    public CapabilityStatus bind(String tenantId, Capability capability, String connectorId) {
        if (!registry.connectorsFor(capability).contains(connectorId)) {
            throw new ApiErrors.BadRequest("Unknown connector '%s' for %s".formatted(connectorId, capability));
        }
        if (ApiConnector.ID.equals(connectorId)) {
            CapabilityStatus status = overview(tenantId).stream()
                    .filter(s -> s.capability().equals(capability.name())).findFirst().orElseThrow();
            if (!status.apiReady()) {
                throw new ApiErrors.BadRequest("Not ready to switch %s to the configured API: %s"
                        .formatted(capability.name(), String.join("; ", status.apiIssues())));
            }
        }
        CapabilityBinding binding = bindings.findById(CapabilityBinding.key(tenantId, capability))
                .orElseGet(() -> new CapabilityBinding(tenantId, capability, connectorId));
        String before = registry.activeConnector(tenantId, capability);
        binding.setConnectorId(connectorId);
        bindings.save(binding);
        if (!before.equals(connectorId)) {
            audit.record(tenantId, com.medsetgo.audit.AuditAction.CAPABILITY_SWITCHED,
                    com.medsetgo.audit.AuditService.Target.of("CAPABILITY", capability.name(), capability.name()),
                    "%s now served by %s".formatted(capability.name(), connectorId.equals("api") ? "the configured API" : "demo data"),
                    com.medsetgo.audit.Changes.start().field("connector", before, connectorId));
        }
        return overview(tenantId).stream().filter(s -> s.capability().equals(capability.name())).findFirst().orElseThrow();
    }
}
