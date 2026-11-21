package com.medsetgo.notify;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

import java.time.Instant;
import java.util.UUID;

/**
 * The email outbox. Written in the same transaction as the notification, sent
 * by {@link EmailDispatcher} afterwards — so a slow or failing mail server
 * never holds up, or rolls back, the warehouse's work.
 */
@Entity
@Table(name = "email_outbox")
public class EmailMessage {

    public enum Status { QUEUED, SENT, FAILED }

    @Id
    private String id = UUID.randomUUID().toString();
    private String tenantId;
    private String recipient;
    private String toAddress;
    private String subject;
    @Column(length = 4000)
    private String body;
    @Enumerated(EnumType.STRING)
    private Status status = Status.QUEUED;
    private int attempts;
    @Column(length = 1000)
    private String lastError;
    private Instant createdAt = Instant.now();
    private Instant sentAt;

    protected EmailMessage() {
    }

    public EmailMessage(String tenantId, String recipient, String toAddress, String subject, String body) {
        this.tenantId = tenantId;
        this.recipient = recipient;
        this.toAddress = toAddress;
        this.subject = subject;
        this.body = body;
    }

    public void sent() { status = Status.SENT; sentAt = Instant.now(); attempts++; }
    public void failed(String error) { attempts++; lastError = error; if (attempts >= 3) status = Status.FAILED; }

    public String getId() { return id; }
    public String getTenantId() { return tenantId; }
    public String getRecipient() { return recipient; }
    public String getToAddress() { return toAddress; }
    public String getSubject() { return subject; }
    public String getBody() { return body; }
    public Status getStatus() { return status; }
    public int getAttempts() { return attempts; }
    public String getLastError() { return lastError; }
    public Instant getCreatedAt() { return createdAt; }
    public Instant getSentAt() { return sentAt; }
}
