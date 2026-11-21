package com.medsetgo.domain.model;

import com.medsetgo.integration.model.MaterialType;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

import java.time.LocalDate;
import java.util.UUID;

/**
 * One BOM line as actually picked by the warehouse. The expected quantity is
 * copied from the mirrored kit template at build time so that a later change to
 * the template cannot rewrite history.
 */
@Entity
@Table(name = "set_build_line")
public class SetBuildLine implements com.medsetgo.tenant.TenantOwned {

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

    private boolean critical;

    private int expectedQuantity;
    private int pickedQuantity;

    /** Lot and expiry matter for implants: an expired implant in a tray is a recall-grade event. */
    private String lotNumber;
    private LocalDate expiryDate;

    protected SetBuildLine() {
    }

    public SetBuildLine(String caseId, String caseKitId, String materialId, String materialName,
                        MaterialType materialType, boolean critical, int expectedQuantity) {
        this.caseId = caseId;
        this.caseKitId = caseKitId;
        this.materialId = materialId;
        this.materialName = materialName;
        this.materialType = materialType;
        this.critical = critical;
        this.expectedQuantity = expectedQuantity;
    }

    public String getId() { return id; }
    public String getCaseId() { return caseId; }
    public String getCaseKitId() { return caseKitId; }
    public String getMaterialId() { return materialId; }
    public String getMaterialName() { return materialName; }
    public MaterialType getMaterialType() { return materialType; }
    public boolean isCritical() { return critical; }
    public int getExpectedQuantity() { return expectedQuantity; }
    public int getPickedQuantity() { return pickedQuantity; }
    public void setPickedQuantity(int pickedQuantity) { this.pickedQuantity = pickedQuantity; }
    public String getLotNumber() { return lotNumber; }
    public void setLotNumber(String lotNumber) { this.lotNumber = lotNumber; }
    public LocalDate getExpiryDate() { return expiryDate; }
    public void setExpiryDate(LocalDate expiryDate) { this.expiryDate = expiryDate; }

    @Override
    public String getTenantId() { return tenantId; }
}
