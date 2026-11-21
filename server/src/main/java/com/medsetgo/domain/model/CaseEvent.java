package com.medsetgo.domain.model;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

import java.time.Instant;
import java.util.UUID;

/**
 * Append-only audit trail. Medical device traceability needs this anyway, and it
 * doubles as the case timeline in the UI. Nothing in here is ever updated.
 */
@Entity
@Table(name = "case_event")
public class CaseEvent implements com.medsetgo.tenant.TenantOwned {

    /** Owning customer. Hibernate filters every query and stamps every insert with it. */
    @org.hibernate.annotations.TenantId
    @jakarta.persistence.Column(name = "tenant_id", nullable = false, updatable = false)
    private String tenantId;

    @Id
    private String id = UUID.randomUUID().toString();

    private String caseId;

    private String type;

    @Enumerated(EnumType.STRING)
    private CaseStatus fromStatus;

    @Enumerated(EnumType.STRING)
    private CaseStatus toStatus;

    private String actor;

    @Column(length = 2000)
    private String detail;

    private Instant occurredAt = Instant.now();

    protected CaseEvent() {
    }

    public CaseEvent(String caseId, String type, CaseStatus fromStatus, CaseStatus toStatus,
                     String actor, String detail) {
        this.caseId = caseId;
        this.type = type;
        this.fromStatus = fromStatus;
        this.toStatus = toStatus;
        this.actor = actor;
        this.detail = detail;
    }

    public String getId() { return id; }
    public String getCaseId() { return caseId; }
    public String getType() { return type; }
    public CaseStatus getFromStatus() { return fromStatus; }
    public CaseStatus getToStatus() { return toStatus; }
    public String getActor() { return actor; }
    public String getDetail() { return detail; }
    public Instant getOccurredAt() { return occurredAt; }

    @Override
    public String getTenantId() { return tenantId; }
}
