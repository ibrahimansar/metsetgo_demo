package com.medsetgo.integration.model;

public record GoodsMovementResult(
        boolean success,
        String documentNumber,
        String message
) {
}
