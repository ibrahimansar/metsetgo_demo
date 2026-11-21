package com.medsetgo.domain.model;

import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

import java.util.UUID;

/**
 * One physical tray required by a case.
 *
 * A surgery rarely needs exactly one set: a long spine case may need two copies
 * of the fixation set plus a cervical set. Each tray is reserved, built,
 * dispatched, returned and inspected on its own, so "two of SP_1" is two rows
 * here rather than a quantity column — there is no such thing as half-returning
 * a quantity of 2.
 */
@Entity
@Table(name = "case_kit")
public class CaseKit implements com.medsetgo.tenant.TenantOwned {

    /** Owning customer. Hibernate filters every query and stamps every insert with it. */
    @org.hibernate.annotations.TenantId
    @jakarta.persistence.Column(name = "tenant_id", nullable = false, updatable = false)
    private String tenantId;

    @Id
    private String id = UUID.randomUUID().toString();

    private String caseId;

    private String kitTemplateId;
    private String kitTemplateName;

    /** 1-based position among the trays of this template on this case. */
    private int sequence;

    /** Assigned at reservation time. */
    private String kitInstanceId;
    private String kitInstanceSerial;

    protected CaseKit() {
    }

    public CaseKit(String caseId, String kitTemplateId, String kitTemplateName, int sequence) {
        this.caseId = caseId;
        this.kitTemplateId = kitTemplateId;
        this.kitTemplateName = kitTemplateName;
        this.sequence = sequence;
    }

    /** What the warehouse calls this tray before a serial is assigned. */
    public String label() {
        return "%s #%d".formatted(kitTemplateId, sequence);
    }

    public void assign(KitInstance instance) {
        this.kitInstanceId = instance.getId();
        this.kitInstanceSerial = instance.getSerialNumber();
    }

    public boolean isAssigned() {
        return kitInstanceId != null;
    }

    public String getId() { return id; }
    public String getCaseId() { return caseId; }
    public String getKitTemplateId() { return kitTemplateId; }
    public String getKitTemplateName() { return kitTemplateName; }
    public int getSequence() { return sequence; }
    public String getKitInstanceId() { return kitInstanceId; }
    public String getKitInstanceSerial() { return kitInstanceSerial; }

    @Override
    public String getTenantId() { return tenantId; }
}
