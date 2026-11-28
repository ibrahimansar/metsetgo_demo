package com.medsetgo.access;

import com.medsetgo.api.error.ApiErrors;
import com.medsetgo.audit.AuditAction;
import com.medsetgo.audit.AuditService;
import com.medsetgo.audit.Changes;
import com.medsetgo.auth.PasswordHasher;
import com.medsetgo.auth.Principal;
import com.medsetgo.auth.Role;
import com.medsetgo.auth.UserAccount;
import com.medsetgo.auth.UserAccountRepository;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.util.Arrays;
import java.util.Collection;
import java.util.EnumSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.regex.Pattern;
import java.util.stream.Collectors;

/**
 * Roles and users of one customer, managed either by the platform admin or by
 * the customer's own administrator. The same rules apply to both, plus two the
 * customer side cannot get around:
 *
 * <ul>
 *   <li><b>No escalation.</b> A customer user can only grant what they hold: a
 *       role they create, or a role they assign, may not carry a permission
 *       they lack — and they may not touch an account more powerful than theirs.</li>
 *   <li><b>No lockout.</b> No change may leave a customer without an active
 *       user who can manage users. The customer administrator role is locked
 *       to every permission for the same reason.</li>
 * </ul>
 */
@Service
public class AccessService {

    private static final Pattern USERNAME = Pattern.compile("[a-z0-9][a-z0-9._@-]{2,60}");

    private final TenantRoleRepository roles;
    private final UserAccountRepository users;
    private final AuditService audit;

    public AccessService(TenantRoleRepository roles, UserAccountRepository users, AuditService audit) {
        this.roles = roles;
        this.users = users;
        this.audit = audit;
    }

    private static AuditService.Target target(TenantRole r) {
        return AuditService.Target.of("ROLE", r.getId(), r.getName());
    }

    private static AuditService.Target target(UserAccount u) {
        return AuditService.Target.of("USER", u.getUsername(), u.getDisplayName() + " (" + u.getUsername() + ")");
    }

    private List<String> roleNamesOf(String tenantId, Collection<String> ids) {
        return ids.isEmpty() ? List.of() : roles.findByTenantIdAndIdIn(tenantId, ids).stream().map(TenantRole::getName).sorted().toList();
    }

    // ----------------------------------------------------------------- views

    public record PermissionInfo(String name, String group, String label, String description) {
    }

    public record RoleTemplate(String key, String label, String description, boolean locked, Set<Permission> permissions) {
    }

    public record Catalog(List<PermissionInfo> permissions, List<RoleTemplate> defaultRoles) {
    }

    public record RoleView(String id, String key, String name, String description, boolean builtIn, boolean locked,
                           boolean modified, Set<Permission> permissions, long users, Instant updatedAt) {
    }

    public record RoleRequest(String name, String description, Set<Permission> permissions) {
    }

    public record UserView(String username, String displayName, boolean active, Instant createdAt, Instant lastLoginAt,
                           List<String> roleIds, List<String> roleNames, Set<Permission> permissions,
                           String email, String partnerId) {
    }

    /** {@code partnerId}: the sales-rep partner this user is, so cases assigned to that rep reach them. "" clears. */
    public record UserRequest(String username, String displayName, String password, Boolean active, List<String> roleIds,
                              String email, String partnerId) {
        public UserRequest(String username, String displayName, String password, Boolean active, List<String> roleIds) {
            this(username, displayName, password, active, roleIds, null, null);
        }
    }

    public Catalog catalog() {
        return new Catalog(
                Arrays.stream(Permission.values())
                        .map(p -> new PermissionInfo(p.name(), p.getGroup(), p.getLabel(), p.getDescription())).toList(),
                Arrays.stream(DefaultRole.values())
                        .map(d -> new RoleTemplate(d.key(), d.getLabel(), d.getDescription(), d.isLocked(), d.getPermissions())).toList());
    }

    // ----------------------------------------------------------------- roles

    /** Idempotent: gives a customer any default role it does not have yet. */
    @Transactional
    public void provisionDefaults(String tenantId) {
        for (DefaultRole template : DefaultRole.values()) {
            java.util.Optional<TenantRole> existing = roles.findByTenantIdAndRoleKey(tenantId, template.key());
            if (existing.isEmpty()) {
                roles.save(TenantRole.from(tenantId, template));
            } else if (existing.get().isLocked() && !existing.get().getPermissions().containsAll(template.getPermissions())) {
                // A locked role means "everything", including permissions added since it was created.
                existing.get().setPermissions(template.getPermissions());
                roles.save(existing.get());
            }
        }
    }

    public TenantRole defaultRole(String tenantId, DefaultRole template) {
        return roles.findByTenantIdAndRoleKey(tenantId, template.key())
                .orElseThrow(() -> new IllegalStateException("Default role %s missing for %s".formatted(template, tenantId)));
    }

    public List<RoleView> roles(String tenantId) {
        List<UserAccount> members = users.findByTenantIdOrderByUsernameAsc(tenantId);
        return roles.findByTenantIdOrderByNameAsc(tenantId).stream().map(r -> view(r, members)).toList();
    }

    @Transactional
    public RoleView createRole(Principal actor, String tenantId, RoleRequest request) {
        String name = requireName(request.name());
        Set<Permission> permissions = requirePermissions(request.permissions());
        requireGrantable(actor, permissions);
        String key = uniqueKey(tenantId, name);
        TenantRole role = roles.save(new TenantRole(tenantId, key, name, trim(request.description()), permissions));
        audit.record(tenantId, AuditAction.ROLE_CREATED, target(role), "Created role '%s' with %d permission(s)".formatted(name, permissions.size()),
                Changes.start().set("permissions", List.of(), permissions));
        return view(role, users.findByTenantIdOrderByUsernameAsc(tenantId));
    }

    @Transactional
    public RoleView updateRole(Principal actor, String tenantId, String roleId, RoleRequest request) {
        return updateRole(actor, tenantId, roleId, request, AuditAction.ROLE_UPDATED);
    }

    private RoleView updateRole(Principal actor, String tenantId, String roleId, RoleRequest request, AuditAction action) {
        TenantRole role = requireRole(tenantId, roleId);
        String nameBefore = role.getName();
        String descriptionBefore = role.getDescription();
        Set<Permission> permissionsBefore = role.getPermissions();
        if (request.name() != null) role.setName(requireName(request.name()));
        if (request.description() != null) role.setDescription(trim(request.description()));
        if (request.permissions() != null) {
            Set<Permission> next = requirePermissions(request.permissions());
            if (role.isLocked() && !next.equals(role.getPermissions())) {
                throw new ApiErrors.BadRequest("'%s' is locked so this customer can always administer itself".formatted(role.getName()));
            }
            // Only what is being added has to be within the actor's reach; removing is always allowed.
            Set<Permission> added = EnumSet.copyOf(next);
            added.removeAll(role.getPermissions());
            requireGrantable(actor, added);
            role.setPermissions(next);
        }
        role.touch();
        roles.save(role);
        ensureAdministrable(tenantId);
        Changes changes = Changes.start().field("name", nameBefore, role.getName()).field("description", descriptionBefore, role.getDescription())
                .set("permissions", permissionsBefore, role.getPermissions());
        if (!changes.isEmpty() || action == AuditAction.ROLE_RESET) {
            audit.record(tenantId, action, target(role), action == AuditAction.ROLE_RESET
                    ? "Reset role '%s' to its default".formatted(role.getName())
                    : "Changed role '%s'".formatted(role.getName()), changes);
        }
        return view(role, users.findByTenantIdOrderByUsernameAsc(tenantId));
    }

    @Transactional
    public RoleView resetRole(Principal actor, String tenantId, String roleId) {
        TenantRole role = requireRole(tenantId, roleId);
        DefaultRole template = Arrays.stream(DefaultRole.values()).filter(d -> d.key().equals(role.getRoleKey())).findFirst()
                .orElseThrow(() -> new ApiErrors.BadRequest("Only default roles can be reset"));
        return updateRole(actor, tenantId, roleId, new RoleRequest(template.getLabel(), template.getDescription(), template.getPermissions()),
                AuditAction.ROLE_RESET);
    }

    @Transactional
    public void deleteRole(Principal actor, String tenantId, String roleId) {
        TenantRole role = requireRole(tenantId, roleId);
        if (role.isLocked()) throw new ApiErrors.BadRequest("'%s' cannot be deleted".formatted(role.getName()));
        requireGrantable(actor, role.getPermissions());
        long holders = users.findByTenantIdOrderByUsernameAsc(tenantId).stream().filter(u -> u.getRoleIds().contains(roleId)).count();
        if (holders > 0) {
            throw new ApiErrors.BadRequest("'%s' is assigned to %d user(s); give them another role first".formatted(role.getName(), holders));
        }
        roles.delete(role);
        audit.record(tenantId, AuditAction.ROLE_DELETED, target(role), "Deleted role '%s'".formatted(role.getName()),
                Changes.start().set("permissions", role.getPermissions(), List.of()));
    }

    // ----------------------------------------------------------------- users

    public List<UserView> users(String tenantId) {
        List<TenantRole> all = roles.findByTenantIdOrderByNameAsc(tenantId);
        return users.findByTenantIdOrderByUsernameAsc(tenantId).stream().map(u -> view(u, all)).toList();
    }

    @Transactional
    public UserView createUser(Principal actor, String tenantId, UserRequest request) {
        String username = request.username() == null ? "" : request.username().trim().toLowerCase(Locale.ROOT);
        if (!USERNAME.matcher(username).matches()) {
            throw new ApiErrors.BadRequest("Username must be 3–61 characters: lowercase letters, digits, . _ @ -");
        }
        if (users.existsById(username)) throw new ApiErrors.BadRequest("Username '%s' is taken".formatted(username));
        requirePassword(request.password());
        List<TenantRole> assigned = requireRoles(tenantId, request.roleIds());
        requireGrantable(actor, union(assigned));

        UserAccount account = new UserAccount(username,
                request.displayName() == null || request.displayName().isBlank() ? username : request.displayName().trim(),
                PasswordHasher.hash(request.password()), Role.CUSTOMER, tenantId);
        account.setRoleIds(assigned.stream().map(TenantRole::getId).toList());
        if (request.active() != null) account.setActive(request.active());
        applyContact(account, request);
        users.save(account);
        audit.record(tenantId, AuditAction.USER_CREATED, target(account), "Created user %s".formatted(account.getUsername()),
                Changes.start().field("displayName", null, account.getDisplayName()).set("roles", List.of(), roleNamesOf(tenantId, account.getRoleIds()))
                        .field("email", null, account.getEmail()).field("salesRep", null, account.getPartnerId())
                        .field("active", null, account.isActive()));
        return view(account, roles.findByTenantIdOrderByNameAsc(tenantId));
    }

    @Transactional
    public UserView updateUser(Principal actor, String tenantId, String username, UserRequest request) {
        UserAccount account = users.findById(username).filter(u -> tenantId.equals(u.getTenantId()))
                .orElseThrow(() -> new ApiErrors.NotFound("User not found"));
        boolean self = actor != null && actor.username().equals(username);
        // Resetting the password of someone more powerful is a way of becoming them.
        requireGrantable(actor, permissions(account));
        String nameBefore = account.getDisplayName();
        String emailBefore = account.getEmail();
        String repBefore = account.getPartnerId();
        boolean activeBefore = account.isActive();
        List<String> rolesBefore = roleNamesOf(tenantId, account.getRoleIds());
        boolean passwordReset = false;

        if (request.displayName() != null && !request.displayName().isBlank()) account.setDisplayName(request.displayName().trim());
        if (request.password() != null && !request.password().isEmpty()) {
            requirePassword(request.password());
            account.setPasswordHash(PasswordHasher.hash(request.password()));
            passwordReset = true;
        }
        if (request.active() != null && request.active() != account.isActive()) {
            if (self && !request.active()) throw new ApiErrors.BadRequest("You cannot disable your own account");
            account.setActive(request.active());
        }
        applyContact(account, request);
        if (request.roleIds() != null) {
            List<TenantRole> assigned = requireRoles(tenantId, request.roleIds());
            Set<String> next = assigned.stream().map(TenantRole::getId).collect(Collectors.toSet());
            if (self && !next.equals(account.getRoleIds()) && !actor.isAdmin()) {
                throw new ApiErrors.BadRequest("You cannot change your own roles; ask another administrator");
            }
            requireGrantable(actor, union(assigned));
            account.setRoleIds(next);
        }
        users.save(account);
        ensureAdministrable(tenantId);

        if (activeBefore != account.isActive()) {
            audit.record(tenantId, account.isActive() ? AuditAction.USER_ENABLED : AuditAction.USER_DISABLED, target(account),
                    "%s %s".formatted(account.isActive() ? "Enabled" : "Disabled", account.getUsername()));
        }
        Changes changes = Changes.start().field("displayName", nameBefore, account.getDisplayName())
                .set("roles", rolesBefore, roleNamesOf(tenantId, account.getRoleIds()))
                .field("email", emailBefore, account.getEmail()).field("salesRep", repBefore, account.getPartnerId());
        if (!changes.isEmpty()) {
            audit.record(tenantId, AuditAction.USER_UPDATED, target(account), "Changed user %s".formatted(account.getUsername()), changes);
        }
        if (passwordReset) {
            audit.record(tenantId, AuditAction.PASSWORD_RESET, target(account), "Reset the password of %s".formatted(account.getUsername()));
        }
        return view(account, roles.findByTenantIdOrderByNameAsc(tenantId));
    }

    @Transactional
    public void assignDefaultRole(String username, DefaultRole template) {
        UserAccount account = users.findById(username).orElseThrow();
        TenantRole role = defaultRole(account.getTenantId(), template);
        account.setRoleIds(List.of(role.getId()));
        users.save(account);
    }

    private static void applyContact(UserAccount account, UserRequest request) {
        if (request.email() != null) {
            String email = request.email().trim();
            if (!email.isEmpty() && !email.matches("[^@\\s]+@[^@\\s]+\\.[^@\\s]+")) {
                throw new ApiErrors.BadRequest("That is not an email address");
            }
            account.setEmail(email.isEmpty() ? null : email);
        }
        if (request.partnerId() != null) account.setPartnerId(request.partnerId().isBlank() ? null : request.partnerId().trim());
    }

    // ----------------------------------------------------------- permissions

    public Set<Permission> permissions(UserAccount account) {
        if (account.getRole() == Role.ADMIN) return EnumSet.allOf(Permission.class);
        if (account.getRoleIds().isEmpty()) return EnumSet.noneOf(Permission.class);
        return union(roles.findByTenantIdAndIdIn(account.getTenantId(), account.getRoleIds()));
    }

    public List<String> roleNames(UserAccount account) {
        if (account.getRoleIds().isEmpty()) return List.of();
        return roles.findByTenantIdAndIdIn(account.getTenantId(), account.getRoleIds()).stream()
                .map(TenantRole::getName).sorted().toList();
    }

    /** Whether this user holds the customer's locked administrator role. */
    public boolean administers(UserAccount account) {
        if (account.getTenantId() == null || account.getRoleIds().isEmpty()) return false;
        return roles.findByTenantIdAndIdIn(account.getTenantId(), account.getRoleIds()).stream().anyMatch(TenantRole::isLocked);
    }

    /** No change may leave a customer with users but nobody able to manage them. */
    void ensureAdministrable(String tenantId) {
        List<UserAccount> members = users.findByTenantIdOrderByUsernameAsc(tenantId);
        if (members.isEmpty()) return;
        boolean someone = members.stream().filter(UserAccount::isActive)
                .anyMatch(u -> permissions(u).contains(Permission.USERS_MANAGE));
        if (!someone) {
            throw new ApiErrors.BadRequest("That would leave nobody at this customer able to manage users. "
                    + "Give another active user a role with 'Manage users' first.");
        }
    }

    private void requireGrantable(Principal actor, Set<Permission> wanted) {
        if (actor == null || actor.isAdmin()) return;
        // The customer administrator does not book, but hands booking out to reps.
        if (actor.administrator()) return;
        Set<Permission> missing = EnumSet.noneOf(Permission.class);
        missing.addAll(wanted);
        missing.removeAll(actor.permissions());
        if (!missing.isEmpty()) {
            throw new ApiErrors.Forbidden("You cannot grant or manage permissions you do not hold: "
                    + missing.stream().map(Permission::getLabel).collect(Collectors.joining(", ")));
        }
    }

    private static Set<Permission> union(Collection<TenantRole> list) {
        Set<Permission> all = EnumSet.noneOf(Permission.class);
        list.forEach(r -> all.addAll(r.getPermissions()));
        return all;
    }

    private List<TenantRole> requireRoles(String tenantId, List<String> ids) {
        if (ids == null || ids.isEmpty()) throw new ApiErrors.BadRequest("Give the user at least one role");
        List<TenantRole> found = roles.findByTenantIdAndIdIn(tenantId, ids);
        if (found.size() != Set.copyOf(ids).size()) throw new ApiErrors.BadRequest("Unknown role for this customer");
        return found;
    }

    private TenantRole requireRole(String tenantId, String roleId) {
        return roles.findByIdAndTenantId(roleId, tenantId).orElseThrow(() -> new ApiErrors.NotFound("Role not found"));
    }

    private static Set<Permission> requirePermissions(Set<Permission> permissions) {
        if (permissions == null || permissions.isEmpty()) throw new ApiErrors.BadRequest("A role needs at least one permission");
        return EnumSet.copyOf(permissions);
    }

    private static String requireName(String name) {
        if (name == null || name.isBlank()) throw new ApiErrors.BadRequest("Role name is required");
        if (name.trim().length() > 60) throw new ApiErrors.BadRequest("Role name is too long");
        return name.trim();
    }

    private String uniqueKey(String tenantId, String name) {
        String base = name.toLowerCase(Locale.ROOT).replaceAll("[^a-z0-9]+", "-").replaceAll("(^-|-$)", "");
        if (base.isEmpty()) base = "role";
        String key = base;
        for (int i = 2; roles.existsByTenantIdAndRoleKey(tenantId, key); i++) key = base + "-" + i;
        return key;
    }

    private static void requirePassword(String password) {
        if (password == null || password.length() < 6) throw new ApiErrors.BadRequest("Password must be at least 6 characters");
    }

    private static String trim(String s) {
        return s == null ? null : s.trim();
    }

    private RoleView view(TenantRole r, List<UserAccount> members) {
        boolean modified = Arrays.stream(DefaultRole.values())
                .filter(d -> d.key().equals(r.getRoleKey()) && r.isBuiltIn())
                .anyMatch(d -> !d.getPermissions().equals(r.getPermissions()));
        long count = members.stream().filter(u -> u.getRoleIds().contains(r.getId())).count();
        return new RoleView(r.getId(), r.getRoleKey(), r.getName(), r.getDescription(), r.isBuiltIn(), r.isLocked(),
                modified, r.getPermissions(), count, r.getUpdatedAt());
    }

    private UserView view(UserAccount u, List<TenantRole> all) {
        List<TenantRole> mine = all.stream().filter(r -> u.getRoleIds().contains(r.getId())).toList();
        return new UserView(u.getUsername(), u.getDisplayName(), u.isActive(), u.getCreatedAt(), u.getLastLoginAt(),
                mine.stream().map(TenantRole::getId).toList(), mine.stream().map(TenantRole::getName).toList(), union(mine),
                u.getEmail(), u.getPartnerId());
    }
}
