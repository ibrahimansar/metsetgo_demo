package com.medsetgo.integration.port;

import com.medsetgo.integration.model.StockSnapshot;

import java.util.List;
import java.util.Optional;

public interface StockPort extends IntegrationPort {

    List<StockSnapshot> stock();

    Optional<StockSnapshot> forMaterial(String materialId);
}
