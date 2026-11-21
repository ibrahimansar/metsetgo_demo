package com.medsetgo.booking;

import com.medsetgo.domain.model.CaseStatus;

import java.util.Collection;
import java.util.EnumSet;
import java.util.List;
import java.util.Set;

/**
 * A booking's status as the sales rep sees it — the order, not the parcels.
 * Never stored: it is always worked out from the booking's reservations.
 */
public enum BookingStatus {
    BOOKING_REQUESTED("Booking requested", "Booking created; material not yet allocated"),
    RESERVED("Reserved", "Material allocated"),
    PROVISIONED("Provisioned", "Material delivered"),
    CANCELLED("Cancelled", "Booking cancelled");

    /** At the hospital or beyond: the material has been delivered. */
    static final Set<CaseStatus> DELIVERED = EnumSet.of(CaseStatus.AT_HOSPITAL, CaseStatus.RETURNED, CaseStatus.IN_INSPECTION,
            CaseStatus.PENDING_RESOLUTION, CaseStatus.INSPECTED, CaseStatus.INVOICED, CaseStatus.CLOSED);

    private final String label;
    private final String description;

    BookingStatus(String label, String description) {
        this.label = label;
        this.description = description;
    }

    public String getLabel() { return label; }
    public String getDescription() { return description; }

    /**
     * Requested while anything is still unallocated; reserved once everything is
     * allocated; provisioned once everything has been delivered. Cancelled
     * reservations do not hold a booking back.
     */
    public static BookingStatus of(Collection<CaseStatus> reservations) {
        List<CaseStatus> live = reservations.stream().filter(s -> s != CaseStatus.CANCELLED).toList();
        if (live.isEmpty()) return CANCELLED;
        if (live.contains(CaseStatus.BOOKED)) return BOOKING_REQUESTED;
        if (DELIVERED.containsAll(live)) return PROVISIONED;
        return RESERVED;
    }

    /** One reservation, in the rep's words. */
    public static BookingStatus of(CaseStatus reservation) {
        return of(List.of(reservation));
    }
}
