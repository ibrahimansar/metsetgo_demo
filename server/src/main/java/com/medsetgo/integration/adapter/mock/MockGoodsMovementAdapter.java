package com.medsetgo.integration.adapter.mock;

import com.medsetgo.integration.Capability;
import com.medsetgo.integration.model.GoodsMovementRequest;
import com.medsetgo.integration.model.GoodsMovementResult;
import com.medsetgo.integration.port.GoodsMovementPort;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

import java.util.concurrent.atomic.AtomicLong;

/**
 * In production this posts a goods issue or receipt through SAP MM. Here it
 * records the call and hands back a plausible document number so the lifecycle
 * can proceed, and keeps the mock stock mirror in step with what it accepted.
 */
@Component
public class MockGoodsMovementAdapter implements GoodsMovementPort {

    private static final Logger log = LoggerFactory.getLogger(MockGoodsMovementAdapter.class);

    private final AtomicLong sequence = new AtomicLong(4900000001L);

    private final MockDataStore store;

    public MockGoodsMovementAdapter(MockDataStore store) {
        this.store = store;
    }

    @Override
    public Capability capability() {
        return Capability.GOODS_MOVEMENT;
    }

    @Override
    public String connectorId() {
        return "mock";
    }

    @Override
    public String connectorLabel() {
        return "Mock goods movement poster";
    }

    @Override
    public boolean mirrored() {
        return false;
    }

    @Override
    public GoodsMovementResult post(GoodsMovementRequest request) {
        String doc = String.valueOf(sequence.getAndIncrement());

        if (request.movementType() == GoodsMovementRequest.MovementType.GOODS_RECEIPT) {
            request.lines().forEach(line -> store.applyReceipt(line.materialId(), line.quantity()));
        }

        log.info("Posting {} for case {} ({} lines) -> document {}",
                request.movementType(), request.caseNumber(), request.lines().size(), doc);
        return new GoodsMovementResult(true, doc,
                "%s posted for %d line(s)".formatted(request.movementType(), request.lines().size()));
    }
}
