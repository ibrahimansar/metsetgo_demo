package com.medsetgo.api.admin;

import com.medsetgo.tenant.TenantAdminService;
import com.medsetgo.tenant.TenantAdminService.TenantRequest;
import com.medsetgo.tenant.TenantAdminService.TenantView;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

@RestController
@RequestMapping("/api/admin/tenants")
public class AdminTenantController {

    private final TenantAdminService tenants;

    public AdminTenantController(TenantAdminService tenants) {
        this.tenants = tenants;
    }

    @GetMapping
    public List<TenantView> list() {
        return tenants.list();
    }

    @PostMapping
    public TenantView create(@RequestBody TenantRequest request) {
        return tenants.create(request);
    }

    @GetMapping("/{tenantId}")
    public TenantView get(@PathVariable String tenantId) {
        return tenants.get(tenantId);
    }

    @PutMapping("/{tenantId}")
    public TenantView update(@PathVariable String tenantId, @RequestBody TenantRequest request) {
        return tenants.update(tenantId, request);
    }
}
