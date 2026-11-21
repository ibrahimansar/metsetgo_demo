package com.medsetgo.integration.hub.model;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Id;
import jakarta.persistence.Index;
import jakarta.persistence.Table;
import jakarta.persistence.UniqueConstraint;

import java.time.Instant;
import java.util.UUID;

/** A customer's record after mapping: canonical JSON, keyed by entity and external id. */
@Entity
@Table(name = "mirror_record",
        uniqueConstraints = @UniqueConstraint(columnNames = {"tenantId", "entity", "externalId"}),
        indexes = @Index(columnList = "tenantId, entity"))
public class MirrorRecord {

    @Id
    private String id = UUID.randomUUID().toString();

    @Column(nullable = false)
    private String tenantId;

    @Enumerated(EnumType.STRING)
    private CanonicalEntity entity;

    private String externalId;

    private String endpointId;

    @Column(length = 20000)
    private String dataJson;

    private Instant syncedAt;

    protected MirrorRecord() {
    }

    public MirrorRecord(String tenantId, CanonicalEntity entity, String externalId) {
        this.tenantId = tenantId;
        this.entity = entity;
        this.externalId = externalId;
    }

    public String getId() { return id; }
    public String getTenantId() { return tenantId; }
    public CanonicalEntity getEntity() { return entity; }
    public String getExternalId() { return externalId; }
    public String getEndpointId() { return endpointId; }
    public void setEndpointId(String endpointId) { this.endpointId = endpointId; }
    public String getDataJson() { return dataJson; }
    public void setDataJson(String dataJson) { this.dataJson = dataJson; }
    public Instant getSyncedAt() { return syncedAt; }
    public void setSyncedAt(Instant syncedAt) { this.syncedAt = syncedAt; }
}
