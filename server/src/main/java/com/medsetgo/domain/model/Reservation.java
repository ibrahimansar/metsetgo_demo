package com.medsetgo.domain.model;

import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

import java.time.LocalDate;
import java.util.UUID;

/**
 * A time-window hold on a physical kit. No ERP availability check understands
 * this shape, which is precisely why MedsetGo owns the reservation ledger.
 */
@Entity
@Table(name = "reservation")
public class Reservation implements com.medsetgo.tenant.TenantOwned {

    public enum Status {
        HELD,
        CONFIRMED,
        RELEASED
    }

    /** Owning customer. Hibernate filters every query and stamps every insert with it. */
    @org.hibernate.annotations.TenantId
    @jakarta.persistence.Column(name = "tenant_id", nullable = false, updatable = false)
    private String tenantId;

    @Id
    private String id = UUID.randomUUID().toString();

    private String caseId;
    private String kitInstanceId;

    /** Includes outbound transit, the surgery itself, return transit and turnaround. */
    private LocalDate blockedFrom;
    private LocalDate blockedTo;

    @Enumerated(EnumType.STRING)
    private Status status = Status.CONFIRMED;

    protected Reservation() {
    }

    public Reservation(String caseId, String kitInstanceId, LocalDate blockedFrom, LocalDate blockedTo) {
        this.caseId = caseId;
        this.kitInstanceId = kitInstanceId;
        this.blockedFrom = blockedFrom;
        this.blockedTo = blockedTo;
    }

    public String getId() { return id; }
    public String getCaseId() { return caseId; }
    public String getKitInstanceId() { return kitInstanceId; }
    public LocalDate getBlockedFrom() { return blockedFrom; }
    public LocalDate getBlockedTo() { return blockedTo; }
    public Status getStatus() { return status; }
    public void setStatus(Status status) { this.status = status; }

    @Override
    public String getTenantId() { return tenantId; }
}
