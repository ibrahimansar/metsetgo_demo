package com.medsetgo.integration.hub.adapter;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.medsetgo.integration.Capability;
import com.medsetgo.integration.hub.model.CanonicalEntity;
import com.medsetgo.integration.hub.service.MirrorStore;
import com.medsetgo.integration.model.KitBomLine;
import com.medsetgo.integration.model.KitTemplate;
import com.medsetgo.integration.model.MaterialRef;
import com.medsetgo.integration.model.MaterialType;
import com.medsetgo.integration.port.MaterialCatalogPort;
import com.medsetgo.tenant.TenantContext;
import org.springframework.stereotype.Component;

import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.function.Function;
import java.util.stream.Collectors;

/** Kit templates, BOMs and materials from whatever the admin mapped for this customer. */
@Component
public class ApiMaterialCatalogAdapter implements MaterialCatalogPort {

    private final MirrorStore mirror;

    public ApiMaterialCatalogAdapter(MirrorStore mirror) {
        this.mirror = mirror;
    }

    @Override public Capability capability() { return Capability.MATERIAL_CATALOG; }
    @Override public String connectorId() { return ApiConnector.ID; }
    @Override public String connectorLabel() { return ApiConnector.LABEL; }

    @Override
    public List<MaterialRef> materials() {
        return mirror.list(TenantContext.current(), CanonicalEntity.MATERIAL).stream().map(ApiMaterialCatalogAdapter::toMaterial).toList();
    }

    @Override
    public Optional<MaterialRef> material(String id) {
        return materials().stream().filter(m -> m.id().equals(id)).findFirst();
    }

    @Override
    public List<KitTemplate> kitTemplates() {
        String tenant = TenantContext.current();
        Map<String, MaterialRef> materials = materials().stream()
                .collect(Collectors.toMap(MaterialRef::id, Function.identity(), (a, b) -> a));
        Map<String, List<ObjectNode>> bomByKit = mirror.list(tenant, CanonicalEntity.KIT_BOM_LINE).stream()
                .collect(Collectors.groupingBy(n -> n.path("kitTemplateId").asText()));

        return mirror.list(tenant, CanonicalEntity.KIT_TEMPLATE).stream().map(k -> {
            String id = k.path("id").asText();
            List<KitBomLine> bom = bomByKit.getOrDefault(id, List.of()).stream().map(line -> {
                String materialId = line.path("materialId").asText();
                MaterialRef material = materials.get(materialId);
                String name = text(line, "materialName");
                if (name == null) name = material == null ? materialId : material.name();
                MaterialType type = line.hasNonNull("type") ? MaterialType.valueOf(line.get("type").asText())
                        : material == null ? MaterialType.INSTRUMENT : material.type();
                return new KitBomLine(materialId, name, type, line.path("quantity").asInt(1), line.path("critical").asBoolean(true));
            }).toList();
            return new KitTemplate(id, k.path("name").asText(), k.path("specialty").asText("GENERAL"),
                    text(k, "description"), k.path("turnaroundDays").asInt(2), bom);
        }).toList();
    }

    @Override
    public Optional<KitTemplate> kitTemplate(String id) {
        return kitTemplates().stream().filter(k -> k.id().equals(id)).findFirst();
    }

    static MaterialRef toMaterial(JsonNode n) {
        return new MaterialRef(
                n.path("id").asText(),
                n.path("name").asText(),
                MaterialType.valueOf(n.path("type").asText("INSTRUMENT")),
                n.path("uom").asText("EA"),
                n.path("lotManaged").asBoolean(false),
                n.path("serialManaged").asBoolean(false),
                text(n, "manufacturer"),
                text(n, "gtin"),
                n.hasNonNull("listPrice") ? n.get("listPrice").decimalValue() : java.math.BigDecimal.ZERO,
                text(n, "currency"));
    }

    static String text(JsonNode n, String field) {
        return n.hasNonNull(field) ? n.get(field).asText() : null;
    }
}
