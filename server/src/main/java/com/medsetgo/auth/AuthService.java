package com.medsetgo.auth;

import com.medsetgo.api.error.ApiErrors;
import com.medsetgo.tenant.Tenant;
import com.medsetgo.tenant.TenantRepository;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.security.SecureRandom;
import java.time.Duration;
import java.time.Instant;
import java.util.Base64;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Opaque bearer tokens held in memory. Enough for a demo with dummy credentials;
 * the seam a real IdP (OIDC) would replace is {@link #authenticate(String)}.
 */
@Service
public class AuthService {

    static final Duration SESSION_TTL = Duration.ofHours(12);
    private static final SecureRandom RANDOM = new SecureRandom();

    private final UserAccountRepository users;
    private final TenantRepository tenants;
    private final com.medsetgo.access.AccessService access;
    private final com.medsetgo.audit.AuditService audit;
    private final Map<String, Session> sessions = new ConcurrentHashMap<>();

    public AuthService(UserAccountRepository users, TenantRepository tenants,
                       @org.springframework.context.annotation.Lazy com.medsetgo.access.AccessService access,
                       com.medsetgo.audit.AuditService audit) {
        this.audit = audit;
        this.users = users;
        this.tenants = tenants;
        this.access = access;
    }

    private record Session(String username, Instant expiresAt) {
    }

    public record LoginResult(String token, Principal user) {
    }

    @Transactional
    public LoginResult login(String username, String password) {
        String normalised = username == null ? "" : username.trim().toLowerCase();
        java.util.Optional<UserAccount> known = users.findById(normalised);
        UserAccount account = known
                .filter(UserAccount::isActive)
                .filter(u -> PasswordHasher.matches(password, u.getPasswordHash()))
                .orElse(null);
        if (account == null) {
            // Recorded on its own: the sign-in is about to fail and roll back.
            audit.recordIndependently(known.map(UserAccount::getTenantId).orElse(null), com.medsetgo.audit.AuditAction.SIGN_IN_FAILED,
                    com.medsetgo.audit.AuditService.Target.of("USER", normalised, normalised),
                    known.isEmpty() ? "Unknown username" : known.get().isActive() ? "Wrong password" : "Account disabled", normalised);
            throw new ApiErrors.Unauthorized("Invalid username or password");
        }

        Principal principal = toPrincipal(account);
        if (account.getRole() == Role.CUSTOMER) {
            boolean tenantActive = tenants.findById(account.getTenantId()).map(Tenant::isActive).orElse(false);
            if (!tenantActive) {
                throw new ApiErrors.Unauthorized("This customer account is disabled");
            }
        }

        account.setLastLoginAt(Instant.now());
        audit.recordAs(account.getUsername(), account.getTenantId(), com.medsetgo.audit.AuditAction.SIGN_IN,
                com.medsetgo.audit.AuditService.Target.of("USER", account.getUsername(), account.getDisplayName()), "Signed in");
        byte[] raw = new byte[32];
        RANDOM.nextBytes(raw);
        String token = Base64.getUrlEncoder().withoutPadding().encodeToString(raw);
        sessions.put(token, new Session(account.getUsername(), Instant.now().plus(SESSION_TTL)));
        return new LoginResult(token, principal);
    }

    public void logout(String token) {
        if (token != null) sessions.remove(token);
    }

    @Transactional(readOnly = true)
    public Optional<Principal> authenticate(String token) {
        if (token == null || token.isBlank()) return Optional.empty();
        Session session = sessions.get(token);
        if (session == null) return Optional.empty();
        if (session.expiresAt().isBefore(Instant.now())) {
            sessions.remove(token);
            return Optional.empty();
        }
        return users.findById(session.username())
                .filter(UserAccount::isActive)
                // Disabling a customer locks out sessions already open, not just new sign-ins.
                .filter(u -> u.getRole() == Role.ADMIN || tenants.findById(u.getTenantId()).map(Tenant::isActive).orElse(false))
                .map(this::toPrincipal);
    }

    private Principal toPrincipal(UserAccount account) {
        String tenantName = account.getTenantId() == null ? null
                : tenants.findById(account.getTenantId()).map(Tenant::getName).orElse(account.getTenantId());
        return new Principal(account.getUsername(), account.getDisplayName(), account.getRole(),
                account.getTenantId(), tenantName, access.roleNames(account), access.permissions(account),
                account.getPartnerId(), access.administers(account));
    }
}
