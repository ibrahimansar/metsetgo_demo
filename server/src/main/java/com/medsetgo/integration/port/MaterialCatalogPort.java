package com.medsetgo.integration.port;

import com.medsetgo.integration.model.KitTemplate;
import com.medsetgo.integration.model.MaterialRef;

import java.util.List;
import java.util.Optional;

public interface MaterialCatalogPort extends IntegrationPort {

    List<KitTemplate> kitTemplates();

    Optional<KitTemplate> kitTemplate(String id);

    List<MaterialRef> materials();

    Optional<MaterialRef> material(String id);
}
