package com.medsetgo.access;

import com.medsetgo.auth.AuthInterceptor;
import com.medsetgo.auth.Principal;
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

import static com.medsetgo.access.Permission.ROLES_MANAGE;
import static com.medsetgo.access.Permission.USERS_MANAGE;

/** A customer's own administrator managing their team. Always scoped to the caller's customer. */
@RestController
@RequestMapping("/api/team")
public class TeamController {

    private final AccessService access;

    public TeamController(AccessService access) {
        this.access = access;
    }

    private static Principal me(HttpServletRequest request) {
        return (Principal) request.getAttribute(AuthInterceptor.PRINCIPAL_ATTRIBUTE);
    }

    @RequiresPermission({USERS_MANAGE, ROLES_MANAGE})
    @GetMapping("/catalog")
    public AccessService.Catalog catalog() {
        return access.catalog();
    }

    @RequiresPermission({USERS_MANAGE, ROLES_MANAGE})
    @GetMapping("/roles")
    public List<AccessService.RoleView> roles(HttpServletRequest request) {
        return access.roles(me(request).tenantId());
    }

    @RequiresPermission(ROLES_MANAGE)
    @PostMapping("/roles")
    public AccessService.RoleView createRole(HttpServletRequest request, @RequestBody AccessService.RoleRequest body) {
        Principal me = me(request);
        return access.createRole(me, me.tenantId(), body);
    }

    @RequiresPermission(ROLES_MANAGE)
    @PutMapping("/roles/{id}")
    public AccessService.RoleView updateRole(HttpServletRequest request, @PathVariable String id, @RequestBody AccessService.RoleRequest body) {
        Principal me = me(request);
        return access.updateRole(me, me.tenantId(), id, body);
    }

    @RequiresPermission(ROLES_MANAGE)
    @PostMapping("/roles/{id}/reset")
    public AccessService.RoleView resetRole(HttpServletRequest request, @PathVariable String id) {
        Principal me = me(request);
        return access.resetRole(me, me.tenantId(), id);
    }

    @RequiresPermission(ROLES_MANAGE)
    @DeleteMapping("/roles/{id}")
    public void deleteRole(HttpServletRequest request, @PathVariable String id) {
        Principal me = me(request);
        access.deleteRole(me, me.tenantId(), id);
    }

    @RequiresPermission(USERS_MANAGE)
    @GetMapping("/users")
    public List<AccessService.UserView> users(HttpServletRequest request) {
        return access.users(me(request).tenantId());
    }

    @RequiresPermission(USERS_MANAGE)
    @PostMapping("/users")
    public AccessService.UserView createUser(HttpServletRequest request, @RequestBody AccessService.UserRequest body) {
        Principal me = me(request);
        return access.createUser(me, me.tenantId(), body);
    }

    @RequiresPermission(USERS_MANAGE)
    @PutMapping("/users/{username}")
    public AccessService.UserView updateUser(HttpServletRequest request, @PathVariable String username,
                                             @RequestBody AccessService.UserRequest body) {
        Principal me = me(request);
        return access.updateUser(me, me.tenantId(), username, body);
    }
}
