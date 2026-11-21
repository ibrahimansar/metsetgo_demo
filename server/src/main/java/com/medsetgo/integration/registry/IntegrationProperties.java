package com.medsetgo.integration.registry;

import com.medsetgo.integration.Capability;
import org.springframework.boot.context.properties.ConfigurationProperties;

import java.util.EnumMap;
import java.util.Map;

/**
 * Per-capability connector selection. In the real product this is per tenant and
 * lives in the database; for the demo it is application configuration.
 */
@ConfigurationProperties(prefix = "medsetgo.integration")
public class IntegrationProperties {

    private Map<Capability, String> connectors = new EnumMap<>(Capability.class);

    public Map<Capability, String> getConnectors() {
        return connectors;
    }

    public void setConnectors(Map<Capability, String> connectors) {
        this.connectors = connectors;
    }
}
