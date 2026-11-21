package com.medsetgo.api;

import com.medsetgo.integration.registry.AdapterRegistry;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

@com.medsetgo.access.RequiresPermission({com.medsetgo.access.Permission.DATA_SOURCES_VIEW})
@RestController
@RequestMapping("/api/integration")
public class IntegrationController {

    private final AdapterRegistry registry;

    public IntegrationController(AdapterRegistry registry) {
        this.registry = registry;
    }

    @GetMapping("/bindings")
    public List<AdapterRegistry.Binding> bindings() {
        return registry.bindings(com.medsetgo.tenant.TenantContext.current());
    }
}
