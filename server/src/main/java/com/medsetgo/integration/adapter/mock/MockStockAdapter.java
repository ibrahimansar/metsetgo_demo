package com.medsetgo.integration.adapter.mock;

import com.medsetgo.integration.Capability;
import com.medsetgo.integration.model.StockSnapshot;
import com.medsetgo.integration.port.StockPort;
import org.springframework.stereotype.Component;

import java.util.List;
import java.util.Optional;

@Component
public class MockStockAdapter implements StockPort {

    private final MockDataStore store;

    public MockStockAdapter(MockDataStore store) {
        this.store = store;
    }

    @Override
    public Capability capability() {
        return Capability.STOCK;
    }

    @Override
    public String connectorId() {
        return "mock";
    }

    @Override
    public String connectorLabel() {
        return "Mock inventory mirror";
    }

    @Override
    public List<StockSnapshot> stock() {
        return store.stock();
    }

    @Override
    public Optional<StockSnapshot> forMaterial(String materialId) {
        return store.stock().stream().filter(s -> s.materialId().equals(materialId)).findFirst();
    }
}
