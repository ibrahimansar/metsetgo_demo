package com.medsetgo.integration.hub.model;

public enum Direction {
    /** We pull records from their system into our mirror (GET, or POST for RFC-style gateways). */
    INBOUND,
    /** We push a command into their system (goods movement, billing) and read back a document number. */
    OUTBOUND
}
