package com.medsetgo.integration.adapter.mock;

import com.medsetgo.integration.Capability;
import com.medsetgo.integration.model.PartnerRef;
import com.medsetgo.integration.model.PartnerType;
import com.medsetgo.integration.port.PartnerPort;
import org.springframework.stereotype.Component;

import java.util.List;
import java.util.Optional;

@Component
public class MockPartnerAdapter implements PartnerPort {

    private final MockDataStore store;

    public MockPartnerAdapter(MockDataStore store) {
        this.store = store;
    }

    @Override
    public Capability capability() {
        return Capability.PARTNER;
    }

    @Override
    public String connectorId() {
        return "mock";
    }

    @Override
    public String connectorLabel() {
        return "Mock CRM (demo fixtures)";
    }

    @Override
    public List<PartnerRef> partners(PartnerType type) {
        if (type == null) {
            return store.partners();
        }
        return store.partners().stream().filter(p -> p.type() == type).toList();
    }

    @Override
    public Optional<PartnerRef> partner(String id) {
        return store.partners().stream().filter(p -> p.id().equals(id)).findFirst();
    }
}
