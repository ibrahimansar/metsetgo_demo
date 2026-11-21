package com.medsetgo.integration.hub.adapter;

import com.medsetgo.integration.Capability;
import com.medsetgo.integration.hub.model.CanonicalEntity;
import com.medsetgo.integration.hub.service.MirrorStore;
import com.medsetgo.integration.model.PartnerRef;
import com.medsetgo.integration.model.PartnerType;
import com.medsetgo.integration.port.PartnerPort;
import com.medsetgo.tenant.TenantContext;
import org.springframework.stereotype.Component;

import java.util.List;
import java.util.Optional;

@Component
public class ApiPartnerAdapter implements PartnerPort {

    private final MirrorStore mirror;

    public ApiPartnerAdapter(MirrorStore mirror) {
        this.mirror = mirror;
    }

    @Override public Capability capability() { return Capability.PARTNER; }
    @Override public String connectorId() { return ApiConnector.ID; }
    @Override public String connectorLabel() { return ApiConnector.LABEL; }

    private List<PartnerRef> all() {
        return mirror.list(TenantContext.current(), CanonicalEntity.PARTNER).stream()
                .map(n -> new PartnerRef(n.path("id").asText(), n.path("name").asText(),
                        PartnerType.valueOf(n.path("type").asText()),
                        ApiMaterialCatalogAdapter.text(n, "city"), ApiMaterialCatalogAdapter.text(n, "country"),
                        ApiMaterialCatalogAdapter.text(n, "parentId")))
                .toList();
    }

    @Override
    public List<PartnerRef> partners(PartnerType type) {
        return type == null ? all() : all().stream().filter(p -> p.type() == type).toList();
    }

    @Override
    public Optional<PartnerRef> partner(String id) {
        return all().stream().filter(p -> p.id().equals(id)).findFirst();
    }
}
