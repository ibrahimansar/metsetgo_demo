package com.medsetgo.domain.model;

/**
 * The lifecycle MedsetGo owns outright. No ERP models this; it is the product.
 */
public enum CaseStatus {
    BOOKED("Surgery booked by the representative"),
    RESERVED("Kit reserved for the surgery window"),
    IN_SET_BUILD("Warehouse is assembling the set"),
    READY_FOR_DISPATCH("Set built and checked, awaiting carrier"),
    DISPATCHED("Goods issued and in transit to the hospital"),
    AT_HOSPITAL("Delivered; surgery pending or performed"),
    RETURNED("Kit received back at the warehouse"),
    IN_INSPECTION("Returned kit is being inspected line by line"),
    PENDING_RESOLUTION("Discrepancies raised with the hospital"),
    INSPECTED("Inspection closed, consumption confirmed"),
    INVOICED("Billing document created in the finance system"),
    CLOSED("Case complete and kit back in circulation"),
    CANCELLED("Surgery cancelled, reservation released");

    private final String description;

    CaseStatus(String description) {
        this.description = description;
    }

    public String getDescription() {
        return description;
    }
}
