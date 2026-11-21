package com.medsetgo.integration.model;

import java.time.Instant;

public record StockSnapshot(
        String materialId,
        String plant,
        int quantityOnHand,
        int quantityBlocked,
        Instant mirroredAt
) {
    public int available() {
        return Math.max(0, quantityOnHand - quantityBlocked);
    }
}
