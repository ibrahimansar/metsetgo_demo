package com.medsetgo.domain.model;

import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

import java.util.UUID;

/**
 * One line of what the surgery asked for, as it was ordered.
 *
 * This is the requirement; {@link CaseKit} is the fulfilment of it for kits.
 * Keeping them apart means "two fixation sets and twelve set screws" survives as
 * a readable order even after the trays are assigned serials.
 */
@Entity
@Table(name = "case_item")
public class CaseItem implements com.medsetgo.tenant.TenantOwned {

    /** Owning customer. Hibernate filters every query and stamps every insert with it. */
    @org.hibernate.annotations.TenantId
    @jakarta.persistence.Column(name = "tenant_id", nullable = false, updatable = false)
    private String tenantId;

    @Id
    private String id = UUID.randomUUID().toString();

    private String caseId;

    @Enumerated(EnumType.STRING)
    private CaseItemType itemType;

    /** Kit template id or material id, depending on the type. Not shown to the person booking. */
    private String itemId;

    private String itemName;

    private int quantity;

    /** KIT, IMPLANT or INSTRUMENT, fixed when ordered so lists need no catalogue lookup. */
    private String itemKind;

    protected CaseItem() {
    }

    public CaseItem(String caseId, CaseItemType itemType, String itemId, String itemName, int quantity) {
        this.caseId = caseId;
        this.itemType = itemType;
        this.itemId = itemId;
        this.itemName = itemName;
        this.quantity = quantity;
    }

    public String getId() { return id; }
    public String getCaseId() { return caseId; }
    public CaseItemType getItemType() { return itemType; }
    public String getItemId() { return itemId; }
    public String getItemName() { return itemName; }
    public int getQuantity() { return quantity; }
    public String getItemKind() {
        return itemKind != null ? itemKind : itemType == CaseItemType.KIT ? "KIT" : "MATERIAL";
    }
    public CaseItem kind(String kind) { this.itemKind = kind; return this; }

    @Override
    public String getTenantId() { return tenantId; }
}
