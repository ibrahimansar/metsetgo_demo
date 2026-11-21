package com.medsetgo.notify;

import com.medsetgo.access.AccessService;
import com.medsetgo.access.Permission;
import com.medsetgo.auth.Role;
import com.medsetgo.auth.UserAccount;
import com.medsetgo.auth.UserAccountRepository;
import org.springframework.data.domain.PageRequest;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.util.Arrays;
import java.util.Collection;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.Function;
import java.util.stream.Collectors;

/**
 * Delivers notifications: finds the people, applies each person's channel
 * preferences, writes the in-app message and queues the email.
 */
@Service
public class NotificationService {

    private final NotificationRepository notifications;
    private final NotificationPreferenceRepository preferences;
    private final EmailMessageRepository outbox;
    private final UserAccountRepository users;
    private final AccessService access;

    public NotificationService(NotificationRepository notifications, NotificationPreferenceRepository preferences,
                               EmailMessageRepository outbox, UserAccountRepository users, AccessService access) {
        this.notifications = notifications;
        this.preferences = preferences;
        this.outbox = outbox;
        this.users = users;
        this.access = access;
    }

    /**
     * {@code bookingLink}: where to send people who cannot open a reservation —
     * a sales rep follows the booking, not its parcels.
     */
    public record Draft(NotificationCategory category, Severity severity, String title, String body, String link,
                        String caseId, String caseNumber, String eventType, String actor, String dedupeKey, String bookingLink) {

        public static Draft of(NotificationCategory category, Severity severity, String title, String body, String link) {
            return new Draft(category, severity, title, body, link, null, null, null, null, null, null);
        }

        public Draft forCase(String caseId, String caseNumber, String eventType, String actor) {
            return new Draft(category, severity, title, body, "/reservations/" + caseId, caseId, caseNumber, eventType, actor, dedupeKey, bookingLink);
        }

        public Draft forBooking(String bookingId) {
            return bookingId == null ? this
                    : new Draft(category, severity, title, body, link == null ? "/bookings/" + bookingId : link, caseId, caseNumber,
                            eventType, actor, dedupeKey, "/bookings/" + bookingId);
        }

        public Draft withActor(String who) {
            return new Draft(category, severity, title, body, link, caseId, caseNumber, eventType, who, dedupeKey, bookingLink);
        }

        public Draft dedupe(String key) {
            return new Draft(category, severity, title, body, link, caseId, caseNumber, eventType, actor, key, bookingLink);
        }
    }

    public record Channels(boolean inApp, boolean email) {
    }

    // ------------------------------------------------------------- audiences

    /** Active users of a customer holding any of the permissions. */
    public Set<String> withPermission(String tenantId, Permission... any) {
        return users.findByTenantIdOrderByUsernameAsc(tenantId).stream()
                .filter(UserAccount::isActive)
                .filter(u -> {
                    Set<Permission> held = access.permissions(u);
                    return Arrays.stream(any).anyMatch(held::contains);
                })
                .map(UserAccount::getUsername)
                .collect(Collectors.toCollection(LinkedHashSet::new));
    }

    /** The user(s) who are this sales-rep partner. */
    public Set<String> linkedTo(String tenantId, String partnerId) {
        if (partnerId == null) return Set.of();
        return users.findByTenantIdOrderByUsernameAsc(tenantId).stream()
                .filter(UserAccount::isActive)
                .filter(u -> partnerId.equals(u.getPartnerId()))
                .map(UserAccount::getUsername)
                .collect(Collectors.toCollection(LinkedHashSet::new));
    }

    /** A username only if it is an active user of this customer — seeds and system actors are not people. */
    public Set<String> user(String tenantId, String username) {
        if (username == null) return Set.of();
        return users.findById(username)
                .filter(UserAccount::isActive)
                .filter(u -> tenantId.equals(u.getTenantId()))
                .map(u -> Set.of(u.getUsername()))
                .orElse(Set.of());
    }

    public Set<String> platformAdmins() {
        return users.findAll().stream()
                .filter(u -> u.getRole() == Role.ADMIN && u.isActive())
                .map(UserAccount::getUsername)
                .collect(Collectors.toSet());
    }

    // -------------------------------------------------------------- delivery

    /**
     * Sends to everyone listed except whoever caused it: nobody needs telling
     * about the click they just made.
     *
     * @return how many in-app notifications were created
     */
    @Transactional
    public int send(String tenantId, Collection<String> recipients, Draft draft) {
        int created = 0;
        for (String recipient : new LinkedHashSet<>(recipients)) {
            if (recipient == null || recipient.equals(draft.actor())) continue;
            if (draft.dedupeKey() != null && notifications.existsByRecipientAndDedupeKey(recipient, draft.dedupeKey())) continue;
            Channels channels = channels(recipient, draft.category());
            boolean inApp = channels.inApp() || draft.severity() == Severity.CRITICAL;
            Draft personal = draft;
            if (draft.bookingLink() != null && !canSeeReservations(recipient)) {
                personal = new Draft(draft.category(), draft.severity(), draft.title(), draft.body(), draft.bookingLink(), draft.caseId(),
                        draft.caseNumber(), draft.eventType(), draft.actor(), draft.dedupeKey(), draft.bookingLink());
            }
            if (inApp) {
                notifications.save(new Notification(tenantId, recipient, personal));
                created++;
            }
            if (channels.email()) {
                users.findById(recipient).map(UserAccount::getEmail).filter(e -> !e.isBlank()).ifPresent(address ->
                        outbox.save(new EmailMessage(tenantId, recipient, address, subject(draft), emailBody(personalLink(draft, recipient)))));
            }
        }
        return created;
    }

    private boolean canSeeReservations(String username) {
        return users.findById(username).map(u -> access.permissions(u).contains(Permission.CASE_VIEW)).orElse(false);
    }

    private Draft personalLink(Draft d, String recipient) {
        return d.bookingLink() != null && !canSeeReservations(recipient)
                ? new Draft(d.category(), d.severity(), d.title(), d.body(), d.bookingLink(), d.caseId(), d.caseNumber(), d.eventType(),
                        d.actor(), d.dedupeKey(), d.bookingLink())
                : d;
    }

    private static String subject(Draft d) {
        String prefix = d.severity() == Severity.CRITICAL ? "[Action needed] " : d.severity() == Severity.WARNING ? "[Attention] " : "";
        return prefix + d.title();
    }

    private static String emailBody(Draft d) {
        return d.body() + (d.link() == null ? "" : "\n\nOpen in MedsetGo: " + d.link())
                + "\n\nYou receive this because of your notification settings in MedsetGo.";
    }

    // ----------------------------------------------------------- preferences

    public Channels channels(String username, NotificationCategory category) {
        return preferences.findById(username + ":" + category.name())
                .map(p -> new Channels(p.isInApp(), p.isEmail()))
                .orElse(new Channels(category.isDefaultInApp(), category.isDefaultEmail()));
    }

    public record PreferenceView(String category, String label, String description, boolean inApp, boolean email,
                                 boolean defaultInApp, boolean defaultEmail) {
    }

    public List<PreferenceView> preferences(String username, boolean admin) {
        Map<NotificationCategory, NotificationPreference> stored = preferences.findByUsername(username).stream()
                .collect(Collectors.toMap(NotificationPreference::getCategory, Function.identity()));
        return Arrays.stream(NotificationCategory.values())
                .filter(c -> admin == (c == NotificationCategory.INTEGRATION))
                .map(c -> {
                    NotificationPreference p = stored.get(c);
                    return new PreferenceView(c.name(), c.getLabel(), c.getDescription(),
                            p == null ? c.isDefaultInApp() : p.isInApp(), p == null ? c.isDefaultEmail() : p.isEmail(),
                            c.isDefaultInApp(), c.isDefaultEmail());
                }).toList();
    }

    @Transactional
    public void savePreference(String username, NotificationCategory category, boolean inApp, boolean email) {
        preferences.save(new NotificationPreference(username, category, inApp, email));
    }

    // ----------------------------------------------------------------- inbox

    public record NotificationView(String id, String category, String severity, String title, String body, String link,
                                   String caseId, String caseNumber, String actor, Instant createdAt, boolean read) {
        static NotificationView of(Notification n) {
            return new NotificationView(n.getId(), n.getCategory().name(), n.getSeverity().name(), n.getTitle(), n.getBody(),
                    n.getLink(), n.getCaseId(), n.getCaseNumber(), n.getActor(), n.getCreatedAt(), n.getReadAt() != null);
        }
    }

    public record Inbox(long unread, List<NotificationView> items) {
    }

    public Inbox inbox(String username, boolean unreadOnly, int limit) {
        PageRequest page = PageRequest.of(0, Math.max(1, Math.min(limit, 200)));
        List<Notification> list = unreadOnly
                ? notifications.findByRecipientAndReadAtIsNullOrderByCreatedAtDesc(username, page)
                : notifications.findByRecipientOrderByCreatedAtDesc(username, page);
        return new Inbox(notifications.countByRecipientAndReadAtIsNull(username), list.stream().map(NotificationView::of).toList());
    }

    @Transactional
    public void markRead(String username, String id) {
        notifications.findByIdAndRecipient(id, username)
                .orElseThrow(() -> new com.medsetgo.api.error.ApiErrors.NotFound("Notification not found"))
                .markRead();
    }

    @Transactional
    public int markAllRead(String username) {
        return notifications.markAllRead(username, Instant.now());
    }
}
