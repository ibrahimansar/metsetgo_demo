package com.medsetgo.integration.registry;

import com.medsetgo.integration.Capability;
import com.medsetgo.integration.hub.model.CapabilityBinding;
import com.medsetgo.integration.hub.repo.CapabilityBindingRepository;
import com.medsetgo.integration.port.IntegrationPort;
import org.springframework.stereotype.Component;

import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;

/**
 * Resolves (tenant, capability) -> adapter at runtime.
 *
 * This is the seam that keeps the domain free of ERP specifics. Core services
 * depend only on ports; which implementation answers is decided per customer
 * on the admin integration page, falling back to application configuration.
 */
@Component
public class AdapterRegistry {

    private final List<IntegrationPort> ports;
    private final IntegrationProperties properties;
    private final CapabilityBindingRepository bindings;

    public AdapterRegistry(List<IntegrationPort> ports, IntegrationProperties properties, CapabilityBindingRepository bindings) {
        this.ports = ports;
        this.properties = properties;
        this.bindings = bindings;
    }

    public String activeConnector(String tenantId, Capability capability) {
        return bindings.findById(CapabilityBinding.key(tenantId, capability))
                .map(CapabilityBinding::getConnectorId)
                .orElseGet(() -> properties.getConnectors().getOrDefault(capability, "mock"));
    }

    @SuppressWarnings("unchecked")
    public <T extends IntegrationPort> T resolve(String tenantId, Capability capability, Class<T> portType) {
        String connectorId = activeConnector(tenantId, capability);

        return (T) ports.stream()
                .filter(portType::isInstance)
                .filter(p -> p.capability() == capability)
                .filter(p -> p.connectorId().equals(connectorId))
                .findFirst()
                .orElseThrow(() -> new IllegalStateException(
                        "No adapter registered for capability %s with connector '%s' (tenant %s). Available: %s"
                                .formatted(capability, connectorId, tenantId, connectorsFor(capability))));
    }

    public List<String> connectorsFor(Capability capability) {
        return ports.stream().filter(p -> p.capability() == capability).map(IntegrationPort::connectorId).distinct().toList();
    }

    public String labelFor(Capability capability, String connectorId) {
        return ports.stream()
                .filter(p -> p.capability() == capability && p.connectorId().equals(connectorId))
                .map(IntegrationPort::connectorLabel)
                .findFirst()
                .orElse("(unbound)");
    }

    /** Snapshot of one customer's wiring. */
    public List<Binding> bindings(String tenantId) {
        Map<Capability, List<IntegrationPort>> byCapability =
                ports.stream().collect(Collectors.groupingBy(IntegrationPort::capability));

        return java.util.Arrays.stream(Capability.values())
                .map(cap -> {
                    String active = activeConnector(tenantId, cap);
                    List<IntegrationPort> candidates = byCapability.getOrDefault(cap, List.of());
                    return new Binding(
                            cap.name(),
                            cap.getDescription(),
                            active,
                            labelFor(cap, active),
                            candidates.stream().map(IntegrationPort::connectorId).toList());
                })
                .toList();
    }

    public record Binding(
            String capability,
            String description,
            String activeConnector,
            String activeConnectorLabel,
            List<String> availableConnectors
    ) {
    }
}
