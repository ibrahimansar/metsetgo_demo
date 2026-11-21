package com.medsetgo.integration.port;

import com.medsetgo.integration.model.GoodsMovementRequest;
import com.medsetgo.integration.model.GoodsMovementResult;

public interface GoodsMovementPort extends IntegrationPort {

    GoodsMovementResult post(GoodsMovementRequest request);
}
