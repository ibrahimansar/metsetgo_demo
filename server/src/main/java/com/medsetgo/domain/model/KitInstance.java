package com.medsetgo.domain.model;

import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

import java.util.UUID;

/**
 * A physical, trackable copy of a kit template. MedsetGo owns these outright:
 * the ERP knows a material exists, it does not know that tray SP_1-003 is
 * currently sitting in theatre 4 at Apollo Chennai.
 */
@Entity
@Table(name = "kit_instance")
public class KitInstance implements com.medsetgo.tenant.TenantOwned {

    /** Owning customer. Hibernate filters every query and stamps every insert with it. */
    @org.hibernate.annotations.TenantId
    @jakarta.persistence.Column(name = "tenant_id", nullable = false, updatable = false)
    private String tenantId;

    @Id
    private String id = UUID.randomUUID().toString();

    private String serialNumber;

    /** References a KitTemplate served by the MATERIAL_CATALOG port. Mirrored id, never a FK. */
    private String kitTemplateId;

    private String kitTemplateName;

    @Enumerated(EnumType.STRING)
    private KitInstanceStatus status = KitInstanceStatus.AVAILABLE;

    private String currentLocation;

    /** Days of cleaning / re-sterilisation before the kit can be reserved again. */
    private int turnaroundDays = 3;

    protected KitInstance() {
    }

    public KitInstance(String serialNumber, String kitTemplateId, String kitTemplateName,
                       String currentLocation, int turnaroundDays) {
        this.serialNumber = serialNumber;
        this.kitTemplateId = kitTemplateId;
        this.kitTemplateName = kitTemplateName;
        this.currentLocation = currentLocation;
        this.turnaroundDays = turnaroundDays;
    }

    public String getId() { return id; }
    public String getSerialNumber() { return serialNumber; }
    public String getKitTemplateId() { return kitTemplateId; }
    public String getKitTemplateName() { return kitTemplateName; }
    public KitInstanceStatus getStatus() { return status; }
    public void setStatus(KitInstanceStatus status) { this.status = status; }
    public String getCurrentLocation() { return currentLocation; }
    public void setCurrentLocation(String currentLocation) { this.currentLocation = currentLocation; }
    public int getTurnaroundDays() { return turnaroundDays; }

    @Override
    public String getTenantId() { return tenantId; }
}
