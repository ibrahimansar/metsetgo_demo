package com.medsetgo.auth;

import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

import java.time.Instant;

@Entity
@Table(name = "user_account")
public class UserAccount {

    @Id
    private String username;

    private String displayName;

    private String passwordHash;

    @Enumerated(EnumType.STRING)
    private Role role;

    /** Null for platform admins. */
    private String tenantId;

    private boolean active = true;

    private String email;

    /** The sales-rep partner record (from master data) this user is; cases assigned to it reach them. */
    private String partnerId;

    private Instant createdAt = Instant.now();

    private Instant lastLoginAt;

    /** Roles of this user's customer ({@code TenantRole} ids). Effective permissions are their union. */
    @jakarta.persistence.ElementCollection(fetch = jakarta.persistence.FetchType.EAGER)
    @jakarta.persistence.CollectionTable(name = "user_role", joinColumns = @jakarta.persistence.JoinColumn(name = "username"))
    @jakarta.persistence.Column(name = "role_id")
    private java.util.Set<String> roleIds = new java.util.HashSet<>();

    protected UserAccount() {
    }

    public UserAccount(String username, String displayName, String passwordHash, Role role, String tenantId) {
        this.username = username;
        this.displayName = displayName;
        this.passwordHash = passwordHash;
        this.role = role;
        this.tenantId = tenantId;
    }

    public String getUsername() { return username; }
    public String getDisplayName() { return displayName; }
    public void setDisplayName(String displayName) { this.displayName = displayName; }
    public String getPasswordHash() { return passwordHash; }
    public void setPasswordHash(String passwordHash) { this.passwordHash = passwordHash; }
    public Role getRole() { return role; }
    public String getTenantId() { return tenantId; }
    public boolean isActive() { return active; }
    public String getEmail() { return email; }
    public void setEmail(String email) { this.email = email; }
    public String getPartnerId() { return partnerId; }
    public void setPartnerId(String partnerId) { this.partnerId = partnerId; }
    public void setActive(boolean active) { this.active = active; }
    public Instant getCreatedAt() { return createdAt; }
    public Instant getLastLoginAt() { return lastLoginAt; }
    public void setLastLoginAt(Instant lastLoginAt) { this.lastLoginAt = lastLoginAt; }
    public java.util.Set<String> getRoleIds() { return java.util.Set.copyOf(roleIds); }
    public void setRoleIds(java.util.Collection<String> ids) { this.roleIds.clear(); this.roleIds.addAll(ids); }
}
