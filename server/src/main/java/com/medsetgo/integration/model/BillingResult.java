package com.medsetgo.integration.model;

import java.math.BigDecimal;

public record BillingResult(
        boolean success,
        String documentNumber,
        BigDecimal totalAmount,
        String currency,
        String message
) {
}
