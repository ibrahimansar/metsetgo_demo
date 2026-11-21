package com.medsetgo.access;

import jakarta.persistence.CollectionTable;
import jakarta.persistence.Column;
import jakarta.persistence.ElementCollection;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.FetchType;
import jakarta.persistence.Id;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.Table;
import jakarta.persistence.UniqueConstraint;

import java.time.Instant;
import java.util.EnumSet;
import java.util.HashSet;
import java.util.Set;
import java.util.UUID;

/** A role as one customer defines it: a name and a set of permissions. */
@Entity
@Table(name = "tenant_role", uniqueConstraints = @UniqueConstraint(columnNames = {"tenantId", "roleKey"}))
public class TenantRole {

    @Id
    private String id = UUID.randomUUID().toString();

    @Column(nullable = false)
    private String tenantId;

    /** Stable slug, e.g. "warehouse"; default roles keep their template's key. */
    @Column(nullable = false)
    private String roleKey;

    private String name;

    @Column(length = 1000)
    private String description;

    /** Created from a {@link DefaultRole}; can be reset to the template. */
    private boolean builtIn;

    /** Permissions cannot change and the role cannot be deleted. */
    private boolean locked;

    @ElementCollection(fetch = FetchType.EAGER)
    @CollectionTable(name = "tenant_role_permission", joinColumns = @JoinColumn(name = "role_id"))
    @Enumerated(EnumType.STRING)
    @Column(name = "permission")
    private Set<Permission> permissions = new HashSet<>();

    private Instant createdAt = Instant.now();
    private Instant updatedAt = Instant.now();

    protected TenantRole() {
    }

    public TenantRole(String tenantId, String roleKey, String name, String description, Set<Permission> permissions) {
        this.tenantId = tenantId;
        this.roleKey = roleKey;
        this.name = name;
        this.description = description;
        this.permissions = new HashSet<>(permissions);
    }

    public static TenantRole from(String tenantId, DefaultRole template) {
        TenantRole role = new TenantRole(tenantId, template.key(), template.getLabel(), template.getDescription(), template.getPermissions());
        role.builtIn = true;
        role.locked = template.isLocked();
        return role;
    }

    public void touch() { this.updatedAt = Instant.now(); }

    public String getId() { return id; }
    public String getTenantId() { return tenantId; }
    public String getRoleKey() { return roleKey; }
    public String getName() { return name; }
    public void setName(String name) { this.name = name; }
    public String getDescription() { return description; }
    public void setDescription(String description) { this.description = description; }
    public boolean isBuiltIn() { return builtIn; }
    public boolean isLocked() { return locked; }
    public Set<Permission> getPermissions() { return permissions.isEmpty() ? EnumSet.noneOf(Permission.class) : EnumSet.copyOf(permissions); }
    public void setPermissions(Set<Permission> permissions) { this.permissions.clear(); this.permissions.addAll(permissions); }
    public Instant getCreatedAt() { return createdAt; }
    public Instant getUpdatedAt() { return updatedAt; }
}
