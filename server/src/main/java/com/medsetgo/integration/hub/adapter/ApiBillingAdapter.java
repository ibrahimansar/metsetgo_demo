package com.medsetgo.integration.hub.adapter;

import com.medsetgo.integration.Capability;
import com.medsetgo.integration.hub.model.CanonicalEntity;
import com.medsetgo.integration.hub.model.SyncRun;
import com.medsetgo.integration.hub.service.OutboundService;
import com.medsetgo.integration.model.BillingRequest;
import com.medsetgo.integration.model.BillingResult;
import com.medsetgo.integration.port.BillingPort;
import com.medsetgo.tenant.TenantContext;
import org.springframework.stereotype.Component;

import java.math.BigDecimal;

@Component
public class ApiBillingAdapter implements BillingPort {

    private final OutboundService outbound;

    public ApiBillingAdapter(OutboundService outbound) {
        this.outbound = outbound;
    }

    @Override public Capability capability() { return Capability.BILLING; }
    @Override public String connectorId() { return ApiConnector.ID; }
    @Override public String connectorLabel() { return ApiConnector.LABEL; }
    @Override public boolean mirrored() { return false; }

    @Override
    public BillingResult createBillableUsage(BillingRequest request) {
        BigDecimal requested = request.lines().stream()
                .map(l -> l.unitPrice().multiply(BigDecimal.valueOf(l.quantity())))
                .reduce(BigDecimal.ZERO, BigDecimal::add);
        try {
            OutboundService.OutboundResult r = outbound.send(TenantContext.current(), CanonicalEntity.BILLING, request, SyncRun.Trigger.TRANSACTION);
            return new BillingResult(r.success(), r.documentNumber(),
                    r.totalAmount() == null ? requested : r.totalAmount(),
                    r.currency() == null ? request.currency() : r.currency(), r.message());
        } catch (RuntimeException e) {
            return new BillingResult(false, null, requested, request.currency(), e.getMessage());
        }
    }
}
