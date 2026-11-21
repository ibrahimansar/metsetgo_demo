package com.medsetgo.domain.model;

import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

import java.time.Instant;
import java.util.UUID;

/**
 * The side-loop off inspection. Not a lifecycle stage: a case can sit here for
 * weeks while the hospital is chased, and it must not block the next surgery.
 */
@Entity
@Table(name = "pending_reservation")
public class PendingReservation implements com.medsetgo.tenant.TenantOwned {

    public enum Reason {
        MISSING,
        DAMAGED
    }

    /** What the hospital came back with. */
    public enum HospitalResponse {
        WILL_RETURN,
        FOUND_AND_RETURNED,
        LOST,
        DAMAGED_IN_THEATRE,
        USED_IN_SURGERY
    }

    public enum Status {
        OPEN,
        AWAITING_RETURN,
        RESOLVED
    }

    /** Owning customer. Hibernate filters every query and stamps every insert with it. */
    @org.hibernate.annotations.TenantId
    @jakarta.persistence.Column(name = "tenant_id", nullable = false, updatable = false)
    private String tenantId;

    @Id
    private String id = UUID.randomUUID().toString();

    private String caseId;
    private String caseNumber;
    private String hospitalId;
    private String hospitalName;

    /** Which tray was short, so the warehouse knows where to look. */
    private String caseKitId;
    private String caseKitLabel;

    private String materialId;
    private String materialName;
    private int quantity;

    @Enumerated(EnumType.STRING)
    private Reason reason;

    @Enumerated(EnumType.STRING)
    private Status status = Status.OPEN;

    @Enumerated(EnumType.STRING)
    private HospitalResponse hospitalResponse;

    private String resolutionNote;

    private Instant raisedAt = Instant.now();
    private Instant resolvedAt;

    protected PendingReservation() {
    }

    public PendingReservation(String caseId, String caseNumber, String hospitalId, String hospitalName,
                              String caseKitId, String caseKitLabel,
                              String materialId, String materialName, int quantity, Reason reason) {
        this.caseId = caseId;
        this.caseNumber = caseNumber;
        this.hospitalId = hospitalId;
        this.hospitalName = hospitalName;
        this.caseKitId = caseKitId;
        this.caseKitLabel = caseKitLabel;
        this.materialId = materialId;
        this.materialName = materialName;
        this.quantity = quantity;
        this.reason = reason;
    }

    /** LOST, DAMAGED_IN_THEATRE and USED_IN_SURGERY all end in a charge to the hospital. */
    public boolean isBillable() {
        return hospitalResponse == HospitalResponse.LOST
                || hospitalResponse == HospitalResponse.DAMAGED_IN_THEATRE
                || hospitalResponse == HospitalResponse.USED_IN_SURGERY;
    }

    public String getId() { return id; }
    public String getCaseId() { return caseId; }
    public String getCaseNumber() { return caseNumber; }
    public String getHospitalId() { return hospitalId; }
    public String getHospitalName() { return hospitalName; }
    public String getCaseKitId() { return caseKitId; }
    public String getCaseKitLabel() { return caseKitLabel; }
    public String getMaterialId() { return materialId; }
    public String getMaterialName() { return materialName; }
    public int getQuantity() { return quantity; }
    public Reason getReason() { return reason; }
    public Status getStatus() { return status; }
    public void setStatus(Status status) { this.status = status; }
    public HospitalResponse getHospitalResponse() { return hospitalResponse; }
    public void setHospitalResponse(HospitalResponse hospitalResponse) { this.hospitalResponse = hospitalResponse; }
    public String getResolutionNote() { return resolutionNote; }
    public void setResolutionNote(String resolutionNote) { this.resolutionNote = resolutionNote; }
    public Instant getRaisedAt() { return raisedAt; }
    public Instant getResolvedAt() { return resolvedAt; }
    public void setResolvedAt(Instant resolvedAt) { this.resolvedAt = resolvedAt; }

    @Override
    public String getTenantId() { return tenantId; }
}
