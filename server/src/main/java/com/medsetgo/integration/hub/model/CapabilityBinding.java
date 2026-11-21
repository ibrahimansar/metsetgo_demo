package com.medsetgo.integration.hub.model;

import com.medsetgo.integration.Capability;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

import java.time.Instant;

/** Which connector answers a capability for one customer: "mock" fixtures or the configured "api". */
@Entity
@Table(name = "capability_binding")
public class CapabilityBinding {

    @Id
    private String id;

    private String tenantId;

    @Enumerated(EnumType.STRING)
    private Capability capability;

    private String connectorId;

    private Instant updatedAt = Instant.now();

    protected CapabilityBinding() {
    }

    public CapabilityBinding(String tenantId, Capability capability, String connectorId) {
        this.id = key(tenantId, capability);
        this.tenantId = tenantId;
        this.capability = capability;
        this.connectorId = connectorId;
    }

    public static String key(String tenantId, Capability capability) {
        return tenantId + ":" + capability.name();
    }

    public String getId() { return id; }
    public String getTenantId() { return tenantId; }
    public Capability getCapability() { return capability; }
    public String getConnectorId() { return connectorId; }
    public void setConnectorId(String connectorId) { this.connectorId = connectorId; this.updatedAt = Instant.now(); }
    public Instant getUpdatedAt() { return updatedAt; }
}
