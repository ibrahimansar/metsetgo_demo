package com.medsetgo.integration.model;

public record KitBomLine(
        String materialId,
        String materialName,
        MaterialType type,
        int quantity,
        /** A critical line blocks dispatch if it is missing from the set build. */
        boolean critical
) {
}
