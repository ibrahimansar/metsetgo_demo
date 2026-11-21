package com.medsetgo.integration.port;

import com.medsetgo.integration.model.PartnerRef;
import com.medsetgo.integration.model.PartnerType;

import java.util.List;
import java.util.Optional;

public interface PartnerPort extends IntegrationPort {

    List<PartnerRef> partners(PartnerType type);

    Optional<PartnerRef> partner(String id);
}
