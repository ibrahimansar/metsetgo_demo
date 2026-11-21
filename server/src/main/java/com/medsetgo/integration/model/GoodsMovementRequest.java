package com.medsetgo.integration.model;

import java.util.List;

public record GoodsMovementRequest(
        String caseNumber,
        MovementType movementType,
        String partnerId,
        List<Line> lines
) {
    public record Line(String materialId, int quantity, String serialOrLot) {}

    public enum MovementType {
        GOODS_ISSUE,
        GOODS_RECEIPT
    }
}
