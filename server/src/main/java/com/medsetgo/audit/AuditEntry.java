package com.medsetgo.audit;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Id;
import jakarta.persistence.Index;
import jakarta.persistence.Table;

import java.time.Instant;
import java.util.UUID;

/**
 * One administrative change. Append-only: there is no update or delete path, in
 * the API or in this class. Written in the same transaction as the change it
 * describes, so a change that rolled back leaves no record and a committed one
 * always does.
 */
@Entity
@Table(name = "audit_log", indexes = {@Index(columnList = "tenantId, occurredAt"), @Index(columnList = "occurredAt")})
public class AuditEntry {

    @Id
    private String id = UUID.randomUUID().toString();
    /** The customer the change concerns; null for platform-level events. */
    private String tenantId;
    private String actor;
    /** ADMIN, CUSTOMER or SYSTEM. */
    private String actorType;
    @Enumerated(EnumType.STRING)
    private AuditAction action;
    private String targetType;
    private String targetId;
    private String targetLabel;
    @Column(length = 1000)
    private String summary;
    /** JSON array of {field, from, to}. Secrets appear as "(set)" / "(changed)", never their value. */
    @Column(length = 20000)
    private String changesJson;
    private String ipAddress;
    private Instant occurredAt = Instant.now();

    protected AuditEntry() {
    }

    public AuditEntry(String tenantId, String actor, String actorType, AuditAction action, String targetType, String targetId,
                      String targetLabel, String summary, String changesJson, String ipAddress) {
        this.tenantId = tenantId;
        this.actor = actor;
        this.actorType = actorType;
        this.action = action;
        this.targetType = targetType;
        this.targetId = targetId;
        this.targetLabel = targetLabel;
        this.summary = summary;
        this.changesJson = changesJson;
        this.ipAddress = ipAddress;
    }

    public String getId() { return id; }
    public String getTenantId() { return tenantId; }
    public String getActor() { return actor; }
    public String getActorType() { return actorType; }
    public AuditAction getAction() { return action; }
    public String getTargetType() { return targetType; }
    public String getTargetId() { return targetId; }
    public String getTargetLabel() { return targetLabel; }
    public String getSummary() { return summary; }
    public String getChangesJson() { return changesJson; }
    public String getIpAddress() { return ipAddress; }
    public Instant getOccurredAt() { return occurredAt; }
}
