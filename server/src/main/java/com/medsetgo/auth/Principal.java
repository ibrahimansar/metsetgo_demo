package com.medsetgo.auth;

import com.medsetgo.access.Permission;

import java.util.List;
import java.util.Set;

/**
 * Who is calling, resolved from the bearer token on every request — so a role
 * change takes effect on the user's next click, not their next sign-in.
 */
public record Principal(
        String username,
        String displayName,
        Role role,
        String tenantId,
        String tenantName,
        List<String> roles,
        Set<Permission> permissions,
        /** The sales-rep partner this user is, if any: "my cases" are the ones assigned to it. */
        String partnerId,
        /** Holds the customer's locked administrator role: may hand out any permission, even ones it lacks. */
        boolean administrator
) {

    public boolean isAdmin() {
        return role == Role.ADMIN;
    }

    public boolean can(Permission permission) {
        return isAdmin() || permissions.contains(permission);
    }
}
