package com.medsetgo.domain.model;

import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

import java.time.Instant;
import java.time.LocalDate;
import java.util.UUID;

/**
 * An order placed on the warehouse because a booked line was short.
 *
 * A booking is never refused for want of stock — the surgery date is fixed by
 * the hospital, not by us — so every shortfall becomes an obligation on the
 * warehouse instead of an error at the representative. This is that obligation,
 * tracked on its own so it can be worked as a queue and answered for later.
 */
@Entity
@Table(name = "demand_request")
public class DemandRequest implements com.medsetgo.tenant.TenantOwned {

    /** Owning customer. Hibernate filters every query and stamps every insert with it. */
    @org.hibernate.annotations.TenantId
    @jakarta.persistence.Column(name = "tenant_id", nullable = false, updatable = false)
    private String tenantId;

    @Id
    private String id = UUID.randomUUID().toString();

    private String caseId;
    private String caseNumber;
    private String hospitalName;

    /** Copied from the case so the queue can be sorted by urgency without a join. */
    private LocalDate surgeryDate;

    @Enumerated(EnumType.STRING)
    private CaseItemType itemType;

    private String itemId;
    private String itemName;

    /** What the case ordered. */
    private int orderedQuantity;

    /** What we could not cover at the time of booking: the size of the job. */
    private int shortQuantity;

    @Enumerated(EnumType.STRING)
    private DemandStatus status = DemandStatus.REQUESTED;

    /** What the warehouse said, either when fulfilling or when refusing. */
    private String note;

    /** New tray serials, or the goods receipt the stock system accepted. */
    private String fulfilmentReference;

    private Instant raisedAt = Instant.now();
    private Instant settledAt;

    protected DemandRequest() {
    }

    public DemandRequest(String caseId, String caseNumber, String hospitalName, LocalDate surgeryDate,
                         CaseItemType itemType, String itemId, String itemName,
                         int orderedQuantity, int shortQuantity) {
        this.caseId = caseId;
        this.caseNumber = caseNumber;
        this.hospitalName = hospitalName;
        this.surgeryDate = surgeryDate;
        this.itemType = itemType;
        this.itemId = itemId;
        this.itemName = itemName;
        this.orderedQuantity = orderedQuantity;
        this.shortQuantity = shortQuantity;
    }

    public String getId() { return id; }
    public String getCaseId() { return caseId; }
    public String getCaseNumber() { return caseNumber; }
    public String getHospitalName() { return hospitalName; }
    public LocalDate getSurgeryDate() { return surgeryDate; }
    public CaseItemType getItemType() { return itemType; }
    public String getItemId() { return itemId; }
    public String getItemName() { return itemName; }
    public int getOrderedQuantity() { return orderedQuantity; }
    public int getShortQuantity() { return shortQuantity; }
    public DemandStatus getStatus() { return status; }
    public void setStatus(DemandStatus status) { this.status = status; }
    public String getNote() { return note; }
    public void setNote(String note) { this.note = note; }
    public String getFulfilmentReference() { return fulfilmentReference; }
    public void setFulfilmentReference(String fulfilmentReference) { this.fulfilmentReference = fulfilmentReference; }
    public Instant getRaisedAt() { return raisedAt; }
    public Instant getSettledAt() { return settledAt; }
    public void setSettledAt(Instant settledAt) { this.settledAt = settledAt; }

    @Override
    public String getTenantId() { return tenantId; }
}
