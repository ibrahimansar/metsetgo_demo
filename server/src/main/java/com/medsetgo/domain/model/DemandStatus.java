package com.medsetgo.domain.model;

/** Where an on-demand order has got to with the warehouse. */
public enum DemandStatus {

    REQUESTED("Raised on the warehouse, nobody has picked it up yet"),
    ACKNOWLEDGED("The warehouse has taken the job on"),
    READY("Supply exists; the case can be reserved"),
    REJECTED("The warehouse cannot supply it in time");

    private final String description;

    DemandStatus(String description) {
        this.description = description;
    }

    public String description() {
        return description;
    }

    public boolean isSettled() {
        return this == READY || this == REJECTED;
    }
}
