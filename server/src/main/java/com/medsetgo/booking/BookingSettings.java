package com.medsetgo.booking;

import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

import java.time.Instant;

/** Per-customer booking rules. */
@Entity
@Table(name = "booking_settings")
public class BookingSettings {

    @Id
    private String tenantId;
    /** The delivery date a new booking proposes: this many days before surgery. */
    private int deliveryLeadDays = 2;
    private Instant updatedAt = Instant.now();
    private String updatedBy;

    protected BookingSettings() {
    }

    public BookingSettings(String tenantId, int deliveryLeadDays) {
        this.tenantId = tenantId;
        this.deliveryLeadDays = deliveryLeadDays;
    }

    public String getTenantId() { return tenantId; }
    public int getDeliveryLeadDays() { return deliveryLeadDays; }
    public void setDeliveryLeadDays(int days, String by) { this.deliveryLeadDays = days; this.updatedAt = Instant.now(); this.updatedBy = by; }
    public Instant getUpdatedAt() { return updatedAt; }
    public String getUpdatedBy() { return updatedBy; }
}
