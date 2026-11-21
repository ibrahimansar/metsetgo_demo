package com.medsetgo.domain.event;

/** A booking was placed; consumed after commit. */
public record BookingCreated(String tenantId, String bookingId, String actor) {
}
