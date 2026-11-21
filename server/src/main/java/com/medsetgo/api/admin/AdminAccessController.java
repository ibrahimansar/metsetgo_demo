package com.medsetgo.api.admin;

import com.medsetgo.access.AccessService;
import com.medsetgo.auth.AuthInterceptor;
import com.medsetgo.auth.Principal;
import com.medsetgo.tenant.TenantAdminService;
import jakarta.servlet.http.HttpServletRequest;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

/** The platform admin managing any customer's roles and users. */
@RestController
@RequestMapping("/api/admin")
public class AdminAccessController {

    private final AccessService access;
    private final TenantAdminService tenants;

    public AdminAccessController(AccessService access, TenantAdminService tenants) {
        this.access = access;
        this.tenants = tenants;
    }

    private static Principal me(HttpServletRequest request) {
        return (Principal) request.getAttribute(AuthInterceptor.PRINCIPAL_ATTRIBUTE);
    }

    @GetMapping("/access/catalog")
    public AccessService.Catalog catalog() {
        return access.catalog();
    }

    @GetMapping("/tenants/{tenantId}/roles")
    public List<AccessService.RoleView> roles(@PathVariable String tenantId) {
        tenants.get(tenantId);
        return access.roles(tenantId);
    }

    @PostMapping("/tenants/{tenantId}/roles")
    public AccessService.RoleView createRole(HttpServletRequest request, @PathVariable String tenantId,
                                             @RequestBody AccessService.RoleRequest body) {
        tenants.get(tenantId);
        return access.createRole(me(request), tenantId, body);
    }

    @PutMapping("/tenants/{tenantId}/roles/{id}")
    public AccessService.RoleView updateRole(HttpServletRequest request, @PathVariable String tenantId, @PathVariable String id,
                                             @RequestBody AccessService.RoleRequest body) {
        return access.updateRole(me(request), tenantId, id, body);
    }

    @PostMapping("/tenants/{tenantId}/roles/{id}/reset")
    public AccessService.RoleView resetRole(HttpServletRequest request, @PathVariable String tenantId, @PathVariable String id) {
        return access.resetRole(me(request), tenantId, id);
    }

    @DeleteMapping("/tenants/{tenantId}/roles/{id}")
    public void deleteRole(HttpServletRequest request, @PathVariable String tenantId, @PathVariable String id) {
        access.deleteRole(me(request), tenantId, id);
    }

    @GetMapping("/tenants/{tenantId}/users")
    public List<AccessService.UserView> users(@PathVariable String tenantId) {
        tenants.get(tenantId);
        return access.users(tenantId);
    }

    @PostMapping("/tenants/{tenantId}/users")
    public AccessService.UserView createUser(HttpServletRequest request, @PathVariable String tenantId,
                                             @RequestBody AccessService.UserRequest body) {
        tenants.get(tenantId);
        return access.createUser(me(request), tenantId, body);
    }

    @PutMapping("/tenants/{tenantId}/users/{username}")
    public AccessService.UserView updateUser(HttpServletRequest request, @PathVariable String tenantId, @PathVariable String username,
                                             @RequestBody AccessService.UserRequest body) {
        return access.updateUser(me(request), tenantId, username, body);
    }
}
