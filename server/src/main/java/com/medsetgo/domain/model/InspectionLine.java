package com.medsetgo.domain.model;

import com.medsetgo.integration.model.MaterialType;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

import java.util.UUID;

/**
 * What came back versus what went out. Everything that does not reconcile turns
 * into a pending reservation against the hospital.
 */
@Entity
@Table(name = "inspection_line")
public class InspectionLine implements com.medsetgo.tenant.TenantOwned {

    /** Owning customer. Hibernate filters every query and stamps every insert with it. */
    @org.hibernate.annotations.TenantId
    @jakarta.persistence.Column(name = "tenant_id", nullable = false, updatable = false)
    private String tenantId;

    @Id
    private String id = UUID.randomUUID().toString();

    private String caseId;

    /** The tray this line belongs to, or null for a loose material ordered on its own. */
    private String caseKitId;

    private String materialId;
    private String materialName;

    @Enumerated(EnumType.STRING)
    private MaterialType materialType;

    private int dispatchedQuantity;
    private int returnedQuantity;
    /** Implants fitted into the patient: billable. */
    private int consumedQuantity;
    private int damagedQuantity;

    protected InspectionLine() {
    }

    public InspectionLine(String caseId, String caseKitId, String materialId, String materialName,
                          MaterialType materialType, int dispatchedQuantity) {
        this.caseId = caseId;
        this.caseKitId = caseKitId;
        this.materialId = materialId;
        this.materialName = materialName;
        this.materialType = materialType;
        this.dispatchedQuantity = dispatchedQuantity;
        settle();
    }

    public boolean isImplant() {
        return materialType == MaterialType.IMPLANT;
    }

    /**
     * Implants are made to be fitted: one that did not come back was used in
     * theatre, not lost. So for an implant, consumed is not counted by the
     * inspector but follows from what was returned (and returned damaged), and
     * an implant can never be "missing". Only instruments, which always come
     * back, can go missing.
     */
    public void settle() {
        if (isImplant()) {
            consumedQuantity = Math.max(0, dispatchedQuantity - returnedQuantity - damagedQuantity);
        }
    }

    /** Anything neither returned, nor consumed, nor accounted as damaged is unexplained. Never true of an implant. */
    public int getMissingQuantity() {
        if (isImplant()) return 0;
        return Math.max(0, dispatchedQuantity - returnedQuantity - consumedQuantity - damagedQuantity);
    }

    public boolean isReconciled() {
        return getMissingQuantity() == 0;
    }

    public String getId() { return id; }
    public String getCaseId() { return caseId; }
    public String getCaseKitId() { return caseKitId; }
    public String getMaterialId() { return materialId; }
    public String getMaterialName() { return materialName; }
    public MaterialType getMaterialType() { return materialType; }
    public int getDispatchedQuantity() { return dispatchedQuantity; }
    public int getReturnedQuantity() { return returnedQuantity; }
    public void setReturnedQuantity(int returnedQuantity) { this.returnedQuantity = returnedQuantity; }
    public int getConsumedQuantity() { return consumedQuantity; }
    public void setConsumedQuantity(int consumedQuantity) { this.consumedQuantity = consumedQuantity; }
    public int getDamagedQuantity() { return damagedQuantity; }
    public void setDamagedQuantity(int damagedQuantity) { this.damagedQuantity = damagedQuantity; }

    @Override
    public String getTenantId() { return tenantId; }
}
