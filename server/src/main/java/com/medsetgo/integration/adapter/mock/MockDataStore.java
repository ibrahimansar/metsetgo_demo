package com.medsetgo.integration.adapter.mock;

import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.medsetgo.integration.model.KitTemplate;
import com.medsetgo.integration.model.MaterialRef;
import com.medsetgo.integration.model.PartnerRef;
import com.medsetgo.integration.model.StockSnapshot;
import jakarta.annotation.PostConstruct;
import org.springframework.core.io.ClassPathResource;
import org.springframework.stereotype.Component;

import java.io.IOException;
import java.io.InputStream;
import java.time.Instant;
import java.util.List;

/**
 * Stands in for the customer's system of record. Everything here is data we
 * deliberately do NOT own: in a real deployment it arrives over an SAP OData
 * service, an Oracle view or a nightly CSV drop.
 */
@Component
public class MockDataStore {

    private final ObjectMapper objectMapper;

    private List<MaterialRef> materials = List.of();
    private List<KitTemplate> kitTemplates = List.of();
    private List<PartnerRef> partners = List.of();
    private List<StockSnapshot> stock = List.of();

    public MockDataStore(ObjectMapper objectMapper) {
        this.objectMapper = objectMapper;
    }

    @PostConstruct
    void load() throws IOException {
        // The fixture price list is in rupees, whatever currency a customer running on it bills in.
        materials = this.<MaterialRef>read("mock/materials.json", new TypeReference<>() {}).stream()
                .map(m -> m.currency() != null ? m : new MaterialRef(m.id(), m.name(), m.type(), m.uom(), m.lotManaged(),
                        m.serialManaged(), m.manufacturer(), m.gtin(), m.listPrice(), "INR"))
                .toList();
        kitTemplates = read("mock/kit-templates.json", new TypeReference<>() {});
        partners = read("mock/partners.json", new TypeReference<>() {});

        List<StockSnapshot> raw = read("mock/stock.json", new TypeReference<>() {});
        Instant mirroredAt = Instant.now();
        stock = raw.stream()
                .map(s -> new StockSnapshot(s.materialId(), s.plant(), s.quantityOnHand(), s.quantityBlocked(), mirroredAt))
                .toList();
    }

    private <T> List<T> read(String path, TypeReference<List<T>> type) throws IOException {
        try (InputStream in = new ClassPathResource(path).getInputStream()) {
            return objectMapper.readValue(in, type);
        }
    }

    public List<MaterialRef> materials() {
        return materials;
    }

    public List<KitTemplate> kitTemplates() {
        return kitTemplates;
    }

    public List<PartnerRef> partners() {
        return partners;
    }

    public List<StockSnapshot> stock() {
        return stock;
    }

    /**
     * Applies a goods receipt the mock ERP accepted.
     *
     * The real mirror would show this at the next sync. A mock that posts a
     * receipt and then still reports the old quantity is not a simpler mock,
     * it is a wrong one, so the pretend system of record stays consistent
     * with itself.
     */
    public synchronized void applyReceipt(String materialId, int quantity) {
        Instant mirroredAt = Instant.now();
        stock = stock.stream()
                .map(s -> s.materialId().equals(materialId)
                        ? new StockSnapshot(s.materialId(), s.plant(),
                                s.quantityOnHand() + quantity, s.quantityBlocked(), mirroredAt)
                        : s)
                .toList();
    }
}
