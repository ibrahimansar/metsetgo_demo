package com.medsetgo.notify;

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

/** One message to one person. Tenant is null for platform-admin notifications. */
@Entity
@Table(name = "notification",
        indexes = @Index(columnList = "recipient, createdAt"),
        uniqueConstraints = @UniqueConstraint(columnNames = {"recipient", "dedupeKey"}))
public class Notification {

    @Id
    private String id = UUID.randomUUID().toString();
    private String tenantId;
    @Column(nullable = false)
    private String recipient;
    @Enumerated(EnumType.STRING)
    private NotificationCategory category;
    @Enumerated(EnumType.STRING)
    private Severity severity;
    private String title;
    @Column(length = 2000)
    private String body;
    /** In-app route to open, e.g. /cases/{id}. */
    private String link;
    private String caseId;
    private String caseNumber;
    private String eventType;
    private String actor;
    /** Stops the same reminder being sent twice. */
    private String dedupeKey;
    private Instant createdAt = Instant.now();
    private Instant readAt;

    protected Notification() {
    }

    public Notification(String tenantId, String recipient, NotificationService.Draft d) {
        this.tenantId = tenantId;
        this.recipient = recipient;
        this.category = d.category();
        this.severity = d.severity();
        this.title = d.title();
        this.body = d.body();
        this.link = d.link();
        this.caseId = d.caseId();
        this.caseNumber = d.caseNumber();
        this.eventType = d.eventType();
        this.actor = d.actor();
        this.dedupeKey = d.dedupeKey();
    }

    public String getId() { return id; }
    public String getTenantId() { return tenantId; }
    public String getRecipient() { return recipient; }
    public NotificationCategory getCategory() { return category; }
    public Severity getSeverity() { return severity; }
    public String getTitle() { return title; }
    public String getBody() { return body; }
    public String getLink() { return link; }
    public String getCaseId() { return caseId; }
    public String getCaseNumber() { return caseNumber; }
    public String getEventType() { return eventType; }
    public String getActor() { return actor; }
    public String getDedupeKey() { return dedupeKey; }
    public Instant getCreatedAt() { return createdAt; }
    public Instant getReadAt() { return readAt; }
    public void markRead() { if (readAt == null) readAt = Instant.now(); }
}
