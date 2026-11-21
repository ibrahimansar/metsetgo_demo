package com.medsetgo.booking;

import com.medsetgo.domain.model.CaseStatus;

/**
 * A reservation's status as customer service sees it. Each stage gathers one or
 * more steps of the internal lifecycle, which stays as fine-grained as the
 * warehouse needs it.
 */
public enum ReservationStage {
    BOOKED("Booked"),
    RESERVED("Reserved"),
    PREPARING_SHIPMENT("Preparing shipment"),
    SHIPPED("Shipped"),
    RETURNED("Returned"),
    INSPECTION_IN_PROGRESS("Inspection in progress"),
    COMPLETED("Completed"),
    CANCELLED("Cancelled");

    private final String label;

    ReservationStage(String label) {
        this.label = label;
    }

    public String getLabel() {
        return label;
    }

    public static ReservationStage of(CaseStatus status) {
        return switch (status) {
            case BOOKED -> BOOKED;
            case RESERVED -> RESERVED;
            case IN_SET_BUILD, READY_FOR_DISPATCH -> PREPARING_SHIPMENT;
            case DISPATCHED, AT_HOSPITAL -> SHIPPED;
            case RETURNED -> RETURNED;
            case IN_INSPECTION, PENDING_RESOLUTION -> INSPECTION_IN_PROGRESS;
            case INSPECTED, INVOICED, CLOSED -> COMPLETED;
            case CANCELLED -> CANCELLED;
        };
    }
}
