package com.medsetgo.booking;

import com.medsetgo.tenant.TenantOwned;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

import java.time.Instant;
import java.time.LocalDate;
import java.util.UUID;

/**
 * What the rep orders at the surgeon's desk: one surgery, any number of kits
 * and items. Each item is fulfilled as its own reservation, because each one is
 * picked, shipped and returned on its own.
 */
@Entity
@Table(name = "booking")
public class Booking implements TenantOwned {

    @org.hibernate.annotations.TenantId
    @Column(name = "tenant_id", nullable = false, updatable = false)
    private String tenantId;

    @Id
    private String id = UUID.randomUUID().toString();

    private String bookingNumber;

    private String hospitalId;
    private String hospitalName;
    private String surgeonId;
    private String surgeonName;
    private String repId;
    private String repName;

    private String patientName;
    /** Hospital record / MRN, if the rep has it. */
    private String patientId;
    /** Free text for the people fulfilling it: laterality, preferences, PO number. */
    @Column(length = 2000)
    private String reference;

    private LocalDate surgeryDate;
    private LocalDate deliveryDate;

    private String bookedBy;
    private Instant createdAt = Instant.now();

    protected Booking() {
    }

    public Booking(String bookingNumber, String hospitalId, String hospitalName, String surgeonId, String surgeonName,
                   String repId, String repName, String patientName, String patientId, String reference,
                   LocalDate surgeryDate, LocalDate deliveryDate, String bookedBy) {
        this.bookingNumber = bookingNumber;
        this.hospitalId = hospitalId;
        this.hospitalName = hospitalName;
        this.surgeonId = surgeonId;
        this.surgeonName = surgeonName;
        this.repId = repId;
        this.repName = repName;
        this.patientName = patientName;
        this.patientId = patientId;
        this.reference = reference;
        this.surgeryDate = surgeryDate;
        this.deliveryDate = deliveryDate;
        this.bookedBy = bookedBy;
    }

    @Override
    public String getTenantId() { return tenantId; }
    public String getId() { return id; }
    public String getBookingNumber() { return bookingNumber; }
    public String getHospitalId() { return hospitalId; }
    public String getHospitalName() { return hospitalName; }
    public String getSurgeonId() { return surgeonId; }
    public String getSurgeonName() { return surgeonName; }
    public String getRepId() { return repId; }
    public String getRepName() { return repName; }
    public String getPatientName() { return patientName; }
    public String getPatientId() { return patientId; }
    public String getReference() { return reference; }
    public LocalDate getSurgeryDate() { return surgeryDate; }
    public LocalDate getDeliveryDate() { return deliveryDate; }
    public String getBookedBy() { return bookedBy; }
    public Instant getCreatedAt() { return createdAt; }
}
