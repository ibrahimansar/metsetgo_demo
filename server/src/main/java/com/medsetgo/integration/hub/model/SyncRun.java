package com.medsetgo.integration.hub.model;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

import java.time.Instant;
import java.util.UUID;

/** One execution of an endpoint: an inbound sync or an outbound command. The integration audit log. */
@Entity
@Table(name = "integration_run")
public class SyncRun {

    public enum Status { RUNNING, SUCCESS, PARTIAL, FAILED }

    public enum Trigger { MANUAL, SCHEDULED, SEED, TRANSACTION, TEST }

    @Id
    private String id = UUID.randomUUID().toString();

    @Column(nullable = false)
    private String tenantId;
    private String endpointId;
    private String endpointName;
    @Enumerated(EnumType.STRING)
    private CanonicalEntity entity;
    @Enumerated(EnumType.STRING)
    private Direction direction;
    @Enumerated(EnumType.STRING)
    private Trigger trigger;
    @Enumerated(EnumType.STRING)
    private Status status = Status.RUNNING;

    private Instant startedAt = Instant.now();
    private Instant finishedAt;

    private int requests;
    private int fetched;
    private int upserted;
    private int removed;
    private int failed;

    @Column(length = 2000)
    private String message;

    /** JSON array of the first record errors: {index, externalId, errors[]}. */
    @Column(length = 20000)
    private String errorsJson;

    @Column(length = 8000)
    private String requestSnippet;
    @Column(length = 8000)
    private String responseSnippet;

    protected SyncRun() {
    }

    public SyncRun(String tenantId, IntegrationEndpoint endpoint, Trigger trigger) {
        this.tenantId = tenantId;
        this.endpointId = endpoint.getId();
        this.endpointName = endpoint.getName();
        this.entity = endpoint.getEntity();
        this.direction = endpoint.getDirection();
        this.trigger = trigger;
    }

    public void finish(Status status, String message) {
        this.status = status;
        this.message = message;
        this.finishedAt = Instant.now();
    }

    public long durationMs() {
        return finishedAt == null ? 0 : finishedAt.toEpochMilli() - startedAt.toEpochMilli();
    }

    public String getId() { return id; }
    public String getTenantId() { return tenantId; }
    public String getEndpointId() { return endpointId; }
    public String getEndpointName() { return endpointName; }
    public CanonicalEntity getEntity() { return entity; }
    public Direction getDirection() { return direction; }
    public Trigger getTrigger() { return trigger; }
    public Status getStatus() { return status; }
    public Instant getStartedAt() { return startedAt; }
    public Instant getFinishedAt() { return finishedAt; }
    public int getRequests() { return requests; }
    public void addRequest() { this.requests++; }
    public int getFetched() { return fetched; }
    public void setFetched(int fetched) { this.fetched = fetched; }
    public int getUpserted() { return upserted; }
    public void setUpserted(int upserted) { this.upserted = upserted; }
    public int getRemoved() { return removed; }
    public void setRemoved(int removed) { this.removed = removed; }
    public int getFailed() { return failed; }
    public void setFailed(int failed) { this.failed = failed; }
    public String getMessage() { return message; }
    public String getErrorsJson() { return errorsJson; }
    public void setErrorsJson(String errorsJson) { this.errorsJson = errorsJson; }
    public String getRequestSnippet() { return requestSnippet; }
    public void setRequestSnippet(String requestSnippet) { this.requestSnippet = requestSnippet; }
    public String getResponseSnippet() { return responseSnippet; }
    public void setResponseSnippet(String responseSnippet) { this.responseSnippet = responseSnippet; }
}
