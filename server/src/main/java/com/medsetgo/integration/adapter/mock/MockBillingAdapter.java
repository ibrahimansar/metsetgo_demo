package com.medsetgo.integration.adapter.mock;

import com.medsetgo.integration.Capability;
import com.medsetgo.integration.model.BillingRequest;
import com.medsetgo.integration.model.BillingResult;
import com.medsetgo.integration.port.BillingPort;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

import java.math.BigDecimal;
import java.util.concurrent.atomic.AtomicLong;

@Component
public class MockBillingAdapter implements BillingPort {

    private static final Logger log = LoggerFactory.getLogger(MockBillingAdapter.class);

    private final AtomicLong sequence = new AtomicLong(9000000001L);

    @Override
    public Capability capability() {
        return Capability.BILLING;
    }

    @Override
    public String connectorId() {
        return "mock";
    }

    @Override
    public String connectorLabel() {
        return "Mock billing document creator";
    }

    @Override
    public boolean mirrored() {
        return false;
    }

    @Override
    public BillingResult createBillableUsage(BillingRequest request) {
        BigDecimal total = request.lines().stream()
                .map(l -> l.unitPrice().multiply(BigDecimal.valueOf(l.quantity())))
                .reduce(BigDecimal.ZERO, BigDecimal::add);
        String doc = String.valueOf(sequence.getAndIncrement());
        log.info("Creating billing document {} for case {} total {}", doc, request.caseNumber(), total);
        return new BillingResult(true, doc, total, request.currency(),
                "Billing document created with %d line(s)".formatted(request.lines().size()));
    }
}
