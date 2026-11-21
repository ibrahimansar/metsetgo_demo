package com.medsetgo.domain.service;

import com.medsetgo.integration.Capability;
import com.medsetgo.integration.model.BillingRequest;
import com.medsetgo.integration.model.BillingResult;
import com.medsetgo.integration.model.GoodsMovementRequest;
import com.medsetgo.integration.model.GoodsMovementResult;
import com.medsetgo.integration.model.KitTemplate;
import com.medsetgo.integration.model.MaterialRef;
import com.medsetgo.integration.model.PartnerRef;
import com.medsetgo.integration.model.PartnerType;
import com.medsetgo.integration.model.StockSnapshot;
import com.medsetgo.integration.port.BillingPort;
import com.medsetgo.integration.port.GoodsMovementPort;
import com.medsetgo.integration.port.MaterialCatalogPort;
import com.medsetgo.integration.port.PartnerPort;
import com.medsetgo.integration.port.StockPort;
import com.medsetgo.integration.registry.AdapterRegistry;
import com.medsetgo.tenant.TenantContext;
import org.springframework.stereotype.Service;

import java.util.List;
import java.util.Optional;

/**
 * The single place the domain reaches outside itself. Services depend on this,
 * never on a concrete adapter, so swapping mock for SAP is a configuration
 * change rather than a code change.
 */
@Service
public class MasterDataService {

    /** Kept for callers that predate tenancy; the live tenant comes from {@link TenantContext}. */
    public static final String DEFAULT_TENANT = TenantContext.DEFAULT_TENANT;

    private final AdapterRegistry registry;

    public MasterDataService(AdapterRegistry registry) {
        this.registry = registry;
    }

    private MaterialCatalogPort catalog() {
        return registry.resolve(TenantContext.current(), Capability.MATERIAL_CATALOG, MaterialCatalogPort.class);
    }

    private PartnerPort partners() {
        return registry.resolve(TenantContext.current(), Capability.PARTNER, PartnerPort.class);
    }

    private StockPort stock() {
        return registry.resolve(TenantContext.current(), Capability.STOCK, StockPort.class);
    }

    public List<KitTemplate> kitTemplates() {
        return catalog().kitTemplates();
    }

    public KitTemplate requireKitTemplate(String id) {
        return catalog().kitTemplate(id)
                .orElseThrow(() -> new IllegalArgumentException("Unknown kit template: " + id));
    }

    public List<MaterialRef> materials() {
        return catalog().materials();
    }

    public Optional<MaterialRef> material(String id) {
        return catalog().material(id);
    }

    public List<PartnerRef> partners(PartnerType type) {
        return partners().partners(type);
    }

    public PartnerRef requirePartner(String id) {
        return partners().partner(id)
                .orElseThrow(() -> new IllegalArgumentException("Unknown partner: " + id));
    }

    public List<StockSnapshot> stockSnapshot() {
        return stock().stock();
    }

    public GoodsMovementResult postGoodsMovement(GoodsMovementRequest request) {
        return registry.resolve(TenantContext.current(), Capability.GOODS_MOVEMENT, GoodsMovementPort.class).post(request);
    }

    public BillingResult createBillingDocument(BillingRequest request) {
        return registry.resolve(TenantContext.current(), Capability.BILLING, BillingPort.class).createBillableUsage(request);
    }
}
