package com.medsetgo.integration;

/**
 * A capability is a narrow slice of functionality that MedsetGo does not own and
 * therefore delegates to whatever system the customer already runs (SAP MM/SD,
 * Oracle, a CSV drop, or our own native tables for customers with no ERP).
 */
public enum Capability {
    MATERIAL_CATALOG("Kit templates, BOMs and material master"),
    PARTNER("Hospitals, surgeons and sales representatives"),
    STOCK("On-hand stock for consumable implants"),
    GOODS_MOVEMENT("Posting goods issue / goods receipt documents"),
    BILLING("Creating billable usage / invoice requests");

    private final String description;

    Capability(String description) {
        this.description = description;
    }

    public String getDescription() {
        return description;
    }
}
