package com.medsetgo.integration.hub.service;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.medsetgo.domain.service.MasterDataService;
import com.medsetgo.integration.hub.model.CanonicalEntity;
import com.medsetgo.integration.model.BillingRequest;
import com.medsetgo.integration.model.GoodsMovementRequest;
import com.medsetgo.integration.model.MaterialRef;
import com.medsetgo.integration.model.MaterialType;
import com.medsetgo.integration.model.PartnerRef;
import com.medsetgo.integration.model.PartnerType;
import com.medsetgo.tenant.TenantContext;
import org.springframework.stereotype.Component;

import java.math.BigDecimal;
import java.util.List;

/**
 * A realistic request to test an outbound endpoint with, built from the
 * customer's own materials and hospitals where they exist, so the test posts
 * something their system will recognise.
 */
@Component
public class SampleRequests {

    private final MasterDataService masterData;
    private final MirrorStore mirror;
    private final ObjectMapper mapper;
    private final com.medsetgo.currency.CurrencyService currency;

    public SampleRequests(MasterDataService masterData, MirrorStore mirror, ObjectMapper mapper,
                          com.medsetgo.currency.CurrencyService currency) {
        this.currency = currency;
        this.masterData = masterData;
        this.mirror = mirror;
        this.mapper = mapper;
    }

    public JsonNode sample(String tenantId, CanonicalEntity entity) {
        return TenantContext.callAs(tenantId, () -> {
            // What the configured API mirrored is what the target system will recognise, even
            // before the customer is switched over to it; fall back to whatever serves them now.
            List<MaterialRef> materials = mirror.list(tenantId, CanonicalEntity.MATERIAL).stream()
                    .map(n -> new MaterialRef(n.path("id").asText(), n.path("name").asText(),
                            MaterialType.valueOf(n.path("type").asText("INSTRUMENT")), "EA", false, false, null, null,
                            n.hasNonNull("listPrice") ? n.get("listPrice").decimalValue() : null, null))
                    .toList();
            if (materials.isEmpty()) materials = safe(masterData::materials);
            List<PartnerRef> hospitals = mirror.list(tenantId, CanonicalEntity.PARTNER).stream()
                    .filter(n -> "HOSPITAL".equals(n.path("type").asText()))
                    .map(n -> new PartnerRef(n.path("id").asText(), n.path("name").asText(), PartnerType.HOSPITAL, null, null, null))
                    .toList();
            if (hospitals.isEmpty()) hospitals = safe(() -> masterData.partners(PartnerType.HOSPITAL));
            MaterialRef implant = materials.stream().filter(m -> m.type() == MaterialType.IMPLANT).findFirst()
                    .orElse(materials.isEmpty() ? null : materials.get(0));
            String materialId = implant == null ? "MAT-001" : implant.id();
            String description = implant == null ? "Sample material" : implant.name();
            BigDecimal price = implant == null || implant.listPrice() == null ? new BigDecimal("100.00") : implant.listPrice();
            String hospitalId = hospitals.isEmpty() ? "HOSP-001" : hospitals.get(0).id();

            Object request = switch (entity) {
                case GOODS_MOVEMENT -> new GoodsMovementRequest("CASE-TEST-0001", GoodsMovementRequest.MovementType.GOODS_ISSUE,
                        hospitalId, List.of(new GoodsMovementRequest.Line(materialId, 2, "LOT-TEST-01")));
                case BILLING -> new BillingRequest("CASE-TEST-0001", hospitalId, currency.baseCurrency(tenantId),
                        List.of(new BillingRequest.Line(materialId, description, 2, price)));
                default -> throw new com.medsetgo.api.error.ApiErrors.BadRequest("Only outbound entities take a request");
            };
            return mapper.valueToTree(request);
        });
    }

    private static <T> List<T> safe(java.util.function.Supplier<List<T>> supplier) {
        try {
            return supplier.get();
        } catch (RuntimeException e) {
            return List.of();
        }
    }
}
