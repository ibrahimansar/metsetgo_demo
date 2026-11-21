package com.medsetgo.notify;

import com.medsetgo.access.RequiresPermission;
import com.medsetgo.api.error.ApiErrors;
import com.medsetgo.auth.AuthInterceptor;
import com.medsetgo.auth.PasswordHasher;
import com.medsetgo.auth.Principal;
import com.medsetgo.auth.UserAccount;
import com.medsetgo.auth.UserAccountRepository;
import jakarta.servlet.http.HttpServletRequest;
import org.springframework.data.domain.PageRequest;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;
import java.util.Map;

/**
 * The signed-in person's own things: inbox, notification settings, profile.
 * Mounted for both audiences, since admins get notifications too.
 */
@RestController
@RequiresPermission
public class NotificationController {

    private final NotificationService notify;
    private final UserAccountRepository users;
    private final EmailMessageRepository outbox;
    private final com.medsetgo.access.AccessService access;
    private final com.medsetgo.audit.AuditService audit;

    public NotificationController(NotificationService notify, UserAccountRepository users, EmailMessageRepository outbox,
                                  com.medsetgo.access.AccessService access, com.medsetgo.audit.AuditService audit) {
        this.audit = audit;
        this.notify = notify;
        this.users = users;
        this.outbox = outbox;
        this.access = access;
    }

    private static Principal me(HttpServletRequest request) {
        return (Principal) request.getAttribute(AuthInterceptor.PRINCIPAL_ATTRIBUTE);
    }

    @GetMapping({"/api/notifications", "/api/admin/notifications"})
    public NotificationService.Inbox inbox(HttpServletRequest request, @RequestParam(defaultValue = "false") boolean unreadOnly,
                                           @RequestParam(defaultValue = "50") int limit) {
        return notify.inbox(me(request).username(), unreadOnly, limit);
    }

    @PostMapping({"/api/notifications/{id}/read", "/api/admin/notifications/{id}/read"})
    public void read(HttpServletRequest request, @PathVariable String id) {
        notify.markRead(me(request).username(), id);
    }

    @PostMapping({"/api/notifications/read-all", "/api/admin/notifications/read-all"})
    public Map<String, Integer> readAll(HttpServletRequest request) {
        return Map.of("updated", notify.markAllRead(me(request).username()));
    }

    @GetMapping({"/api/notifications/preferences", "/api/admin/notifications/preferences"})
    public List<NotificationService.PreferenceView> preferences(HttpServletRequest request) {
        Principal me = me(request);
        return notify.preferences(me.username(), me.isAdmin());
    }

    public record PreferenceRequest(NotificationCategory category, boolean inApp, boolean email) {
    }

    @PutMapping({"/api/notifications/preferences", "/api/admin/notifications/preferences"})
    public List<NotificationService.PreferenceView> savePreferences(HttpServletRequest request, @RequestBody List<PreferenceRequest> body) {
        Principal me = me(request);
        for (PreferenceRequest p : body) {
            if (p.category() == null) throw new ApiErrors.BadRequest("Unknown category");
            notify.savePreference(me.username(), p.category(), p.inApp(), p.email());
        }
        return notify.preferences(me.username(), me.isAdmin());
    }

    // ------------------------------------------------------------------ profile

    public record Profile(String username, String displayName, String email, String partnerId, String tenantName,
                          List<String> roles, java.util.Set<com.medsetgo.access.Permission> permissions) {
    }

    public record ProfileRequest(String displayName, String email, String currentPassword, String newPassword) {
    }

    @GetMapping({"/api/profile", "/api/admin/profile"})
    public Profile profile(HttpServletRequest request) {
        Principal me = me(request);
        UserAccount u = users.findById(me.username()).orElseThrow();
        return new Profile(u.getUsername(), u.getDisplayName(), u.getEmail(), u.getPartnerId(), me.tenantName(), me.roles(), me.permissions());
    }

    @Transactional
    @PutMapping({"/api/profile", "/api/admin/profile"})
    public Profile updateProfile(HttpServletRequest request, @RequestBody ProfileRequest body) {
        UserAccount u = users.findById(me(request).username()).orElseThrow();
        if (body.displayName() != null && !body.displayName().isBlank()) u.setDisplayName(body.displayName().trim());
        if (body.email() != null) {
            String email = body.email().trim();
            if (!email.isEmpty() && !email.matches("[^@\\s]+@[^@\\s]+\\.[^@\\s]+")) throw new ApiErrors.BadRequest("That is not an email address");
            u.setEmail(email.isEmpty() ? null : email);
        }
        if (body.newPassword() != null && !body.newPassword().isEmpty()) {
            if (!PasswordHasher.matches(body.currentPassword(), u.getPasswordHash())) {
                throw new ApiErrors.BadRequest("Current password is wrong");
            }
            if (body.newPassword().length() < 6) throw new ApiErrors.BadRequest("New password must be at least 6 characters");
            u.setPasswordHash(PasswordHasher.hash(body.newPassword()));
            audit.record(u.getTenantId(), com.medsetgo.audit.AuditAction.OWN_PASSWORD_CHANGED,
                    com.medsetgo.audit.AuditService.Target.of("USER", u.getUsername(), u.getDisplayName()), "Changed their own password");
        }
        users.save(u);
        return profile(request);
    }

    /** Who can be @mentioned: active colleagues at the same customer. */
    public record Colleague(String username, String displayName, List<String> roles) {
    }

    @GetMapping("/api/team/directory")
    public List<Colleague> directory(HttpServletRequest request) {
        return users.findByTenantIdOrderByUsernameAsc(me(request).tenantId()).stream()
                .filter(UserAccount::isActive)
                .map(u -> new Colleague(u.getUsername(), u.getDisplayName(), access.roleNames(u)))
                .toList();
    }

    // ------------------------------------------------------------------- outbox

    public record OutboxView(String id, String tenantId, String recipient, String toAddress, String subject, String body,
                             String status, int attempts, java.time.Instant createdAt, java.time.Instant sentAt) {
    }

    @GetMapping("/api/admin/outbox")
    public List<OutboxView> outbox(@RequestParam(defaultValue = "100") int limit) {
        return outbox.findAllByOrderByCreatedAtDesc(PageRequest.of(0, Math.min(500, Math.max(1, limit)))).stream()
                .map(m -> new OutboxView(m.getId(), m.getTenantId(), m.getRecipient(), m.getToAddress(), m.getSubject(), m.getBody(),
                        m.getStatus().name(), m.getAttempts(), m.getCreatedAt(), m.getSentAt()))
                .toList();
    }
}
