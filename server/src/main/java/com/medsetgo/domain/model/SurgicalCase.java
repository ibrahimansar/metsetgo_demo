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
 * The aggregate root of the whole product. One surgery, one kit, one lifecycle.
 */
@Entity
@Table(name = "surgical_case")
public class SurgicalCase implements com.medsetgo.tenant.TenantOwned {

    /** Owning customer. Hibernate filters every query and stamps every insert with it. */
    @org.hibernate.annotations.TenantId
    @jakarta.persistence.Column(name = "tenant_id", nullable = false, updatable = false)
    private String tenantId;

    @Id
    private String id = UUID.randomUUID().toString();

    private String caseNumber;

    // Mirrored references. Ids only - the names are denormalised for display so a
    // case detail page does not fan out to the ERP on every render.
    private String hospitalId;
    private String hospitalName;
    private String surgeonId;
    private String surgeonName;
    private String repId;
    private String repName;

    private LocalDate surgeryDate;

    @Enumerated(EnumType.STRING)
    private CaseStatus status = CaseStatus.BOOKED;

    private String notes;

    /** The user who booked it: they hear about its progress. */
    private String bookedBy;

    /** The booking this reservation fulfils one item of. Null only for cases made directly in tests. */
    private String bookingId;
    private String bookingNumber;
    private String patientName;
    private LocalDate deliveryDate;

    private String goodsIssueDocument;
    private String billingDocument;

    private Instant createdAt = Instant.now();
    private Instant updatedAt = Instant.now();

    protected SurgicalCase() {
    }

    public SurgicalCase(String caseNumber, String hospitalId, String hospitalName,
                        String surgeonId, String surgeonName, String repId, String repName,
                        LocalDate surgeryDate, String notes) {
        this.caseNumber = caseNumber;
        this.hospitalId = hospitalId;
        this.hospitalName = hospitalName;
        this.surgeonId = surgeonId;
        this.surgeonName = surgeonName;
        this.repId = repId;
        this.repName = repName;
        this.surgeryDate = surgeryDate;
        this.notes = notes;
    }

    public void touch() {
        this.updatedAt = Instant.now();
    }

    public String getId() { return id; }
    public String getCaseNumber() { return caseNumber; }
    public String getHospitalId() { return hospitalId; }
    public String getHospitalName() { return hospitalName; }
    public String getSurgeonId() { return surgeonId; }
    public String getSurgeonName() { return surgeonName; }
    public String getRepId() { return repId; }
    public String getRepName() { return repName; }
    public LocalDate getSurgeryDate() { return surgeryDate; }
    public CaseStatus getStatus() { return status; }
    public void setStatus(CaseStatus status) { this.status = status; }
    public String getNotes() { return notes; }
    public String getBookedBy() { return bookedBy; }
    public String getBookingId() { return bookingId; }
    public String getBookingNumber() { return bookingNumber; }
    public String getPatientName() { return patientName; }
    public LocalDate getDeliveryDate() { return deliveryDate; }

    public void belongsTo(com.medsetgo.booking.Booking booking) {
        this.bookingId = booking.getId();
        this.bookingNumber = booking.getBookingNumber();
        this.patientName = booking.getPatientName();
        this.deliveryDate = booking.getDeliveryDate();
    }
    public void setBookedBy(String bookedBy) { this.bookedBy = bookedBy; }
    public void setNotes(String notes) { this.notes = notes; }
    public String getGoodsIssueDocument() { return goodsIssueDocument; }
    public void setGoodsIssueDocument(String goodsIssueDocument) { this.goodsIssueDocument = goodsIssueDocument; }
    public String getBillingDocument() { return billingDocument; }
    public void setBillingDocument(String billingDocument) { this.billingDocument = billingDocument; }
    public Instant getCreatedAt() { return createdAt; }
    public Instant getUpdatedAt() { return updatedAt; }

    @Override
    public String getTenantId() { return tenantId; }
}
