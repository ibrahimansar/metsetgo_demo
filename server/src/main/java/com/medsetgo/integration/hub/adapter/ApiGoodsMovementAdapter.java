package com.medsetgo.integration.hub.adapter;

import com.medsetgo.integration.Capability;
import com.medsetgo.integration.hub.model.CanonicalEntity;
import com.medsetgo.integration.hub.model.SyncRun;
import com.medsetgo.integration.hub.service.OutboundService;
import com.medsetgo.integration.model.GoodsMovementRequest;
import com.medsetgo.integration.model.GoodsMovementResult;
import com.medsetgo.integration.port.GoodsMovementPort;
import com.medsetgo.tenant.TenantContext;
import org.springframework.stereotype.Component;

@Component
public class ApiGoodsMovementAdapter implements GoodsMovementPort {

    private final OutboundService outbound;

    public ApiGoodsMovementAdapter(OutboundService outbound) {
        this.outbound = outbound;
    }

    @Override public Capability capability() { return Capability.GOODS_MOVEMENT; }
    @Override public String connectorId() { return ApiConnector.ID; }
    @Override public String connectorLabel() { return ApiConnector.LABEL; }
    @Override public boolean mirrored() { return false; }

    @Override
    public GoodsMovementResult post(GoodsMovementRequest request) {
        try {
            OutboundService.OutboundResult r = outbound.send(TenantContext.current(), CanonicalEntity.GOODS_MOVEMENT, request, SyncRun.Trigger.TRANSACTION);
            return new GoodsMovementResult(r.success(), r.documentNumber(), r.message());
        } catch (RuntimeException e) {
            return new GoodsMovementResult(false, null, e.getMessage());
        }
    }
}
