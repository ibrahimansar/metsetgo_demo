package com.medsetgo.integration.model;

import java.math.BigDecimal;
import java.util.List;

public record BillingRequest(
        String caseNumber,
        String hospitalId,
        /** ISO 4217: the customer's base currency; every line is already in it. */
        String currency,
        List<Line> lines
) {
    public record Line(String materialId, String description, int quantity, BigDecimal unitPrice) {}
}
