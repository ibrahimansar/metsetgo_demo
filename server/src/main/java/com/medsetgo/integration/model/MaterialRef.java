package com.medsetgo.integration.model;

/**
 * Canonical material. Deliberately free of ERP vocabulary: no MATNR, no WERKS.
 * Adapters translate from the source system into this shape.
 */
public record MaterialRef(
        String id,
        String name,
        MaterialType type,
        String uom,
        boolean lotManaged,
        boolean serialManaged,
        String manufacturer,
        String gtin,
        java.math.BigDecimal listPrice,
        /** ISO 4217 of listPrice; null means the customer's base currency. */
        String currency
) {
}
