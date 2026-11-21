package com.medsetgo.integration.adapter.mock;

import com.medsetgo.integration.Capability;
import com.medsetgo.integration.model.KitTemplate;
import com.medsetgo.integration.model.MaterialRef;
import com.medsetgo.integration.port.MaterialCatalogPort;
import org.springframework.stereotype.Component;

import java.util.List;
import java.util.Optional;

@Component
public class MockMaterialCatalogAdapter implements MaterialCatalogPort {

    private final MockDataStore store;

    public MockMaterialCatalogAdapter(MockDataStore store) {
        this.store = store;
    }

    @Override
    public Capability capability() {
        return Capability.MATERIAL_CATALOG;
    }

    @Override
    public String connectorId() {
        return "mock";
    }

    @Override
    public String connectorLabel() {
        return "Mock ERP (demo fixtures)";
    }

    @Override
    public List<KitTemplate> kitTemplates() {
        return store.kitTemplates();
    }

    @Override
    public Optional<KitTemplate> kitTemplate(String id) {
        return store.kitTemplates().stream().filter(k -> k.id().equals(id)).findFirst();
    }

    @Override
    public List<MaterialRef> materials() {
        return store.materials();
    }

    @Override
    public Optional<MaterialRef> material(String id) {
        return store.materials().stream().filter(m -> m.id().equals(id)).findFirst();
    }
}
