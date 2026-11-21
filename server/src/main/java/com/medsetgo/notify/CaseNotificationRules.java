package com.medsetgo.notify;

import com.medsetgo.booking.Booking;
import com.medsetgo.booking.BookingRepository;
import com.medsetgo.booking.BookingStatus;
import com.medsetgo.domain.event.BookingCreated;
import com.medsetgo.domain.event.CaseActivity;
import com.medsetgo.domain.model.CaseStatus;
import com.medsetgo.domain.model.SurgicalCase;
import com.medsetgo.domain.repo.CaseItemRepository;
import com.medsetgo.domain.repo.SurgicalCaseRepository;
import com.medsetgo.tenant.TenantContext;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.event.TransactionPhase;
import org.springframework.transaction.event.TransactionalEventListener;
import org.springframework.transaction.support.TransactionTemplate;

import java.time.LocalDate;
import java.time.format.DateTimeFormatter;
import java.time.temporal.ChronoUnit;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.stream.Collectors;

import static com.medsetgo.access.Permission.CASE_RESERVE;
import static com.medsetgo.access.Permission.DEMAND_FULFIL;
import static com.medsetgo.access.Permission.DISPATCH;
import static com.medsetgo.access.Permission.INVOICE;
import static com.medsetgo.access.Permission.PENDING_RESOLVE;
import static com.medsetgo.access.Permission.RETURN_INSPECT;
import static com.medsetgo.access.Permission.SET_BUILD;

/**
 * Who hears about what, in the order-and-parcels model:
 *
 * <ul>
 *   <li><b>Customer service</b> — whoever holds the permission for the next step
 *       — hears about each reservation as it reaches that step.</li>
 *   <li><b>The sales rep</b> (the user linked to the booking's rep, and whoever
 *       placed the booking) hears about the <em>booking</em>: when it is placed for
 *       them, when all its material is allocated, when all of it is delivered —
 *       and about anything that goes wrong with one of its items.</li>
 * </ul>
 *
 * Runs after commit, so a booking that rolled back never notifies anyone.
 */
@Component
public class CaseNotificationRules {

    private static final Logger log = LoggerFactory.getLogger(CaseNotificationRules.class);
    private static final DateTimeFormatter DAY = DateTimeFormatter.ofPattern("EEE d MMM", Locale.ENGLISH);

    private final NotificationService notify;
    private final SurgicalCaseRepository cases;
    private final CaseItemRepository items;
    private final BookingRepository bookings;
    private final TransactionTemplate tx;

    public CaseNotificationRules(NotificationService notify, SurgicalCaseRepository cases, CaseItemRepository items,
                                 BookingRepository bookings, PlatformTransactionManager txManager) {
        this.notify = notify;
        this.cases = cases;
        this.items = items;
        this.bookings = bookings;
        this.tx = new TransactionTemplate(txManager);
        this.tx.setPropagationBehavior(TransactionDefinition.PROPAGATION_REQUIRES_NEW);
    }

    @TransactionalEventListener(phase = TransactionPhase.AFTER_COMMIT, fallbackExecution = true)
    public void on(CaseActivity activity) {
        safely(activity.tenantId(), "%s on %s".formatted(activity.type(), activity.caseId()), () -> handle(activity));
    }

    @TransactionalEventListener(phase = TransactionPhase.AFTER_COMMIT, fallbackExecution = true)
    public void on(BookingCreated created) {
        safely(created.tenantId(), "booking " + created.bookingId(), () -> {
            Booking b = bookings.findById(created.bookingId()).orElse(null);
            if (b == null) return;
            int count = (int) cases.findAll().stream().filter(c -> b.getId().equals(c.getBookingId())).count();
            notify.send(created.tenantId(), notify.linkedTo(created.tenantId(), b.getRepId()), NotificationService.Draft.of(
                    NotificationCategory.BOOKINGS, Severity.INFO, "Booking %s placed for you".formatted(b.getBookingNumber()),
                    "%s, surgery %s, %d item(s)%s.".formatted(b.getHospitalName(), describe(b.getSurgeryDate()), count,
                            b.getPatientName() == null ? "" : ", patient " + b.getPatientName()),
                    "/bookings/" + b.getId()).forBooking(b.getId()).withActor(created.actor()));
        });
    }

    private void safely(String tenant, String what, Runnable work) {
        try {
            TenantContext.runAs(tenant, () -> tx.executeWithoutResult(s -> work.run()));
        } catch (RuntimeException e) {
            // A notification is never worth failing the warehouse's work for.
            log.warn("Notification for {} failed: {}", what, e.getMessage());
        }
    }

    private void handle(CaseActivity a) {
        SurgicalCase c = cases.findById(a.caseId()).orElse(null);
        if (c == null) return;
        String t = a.tenantId();
        String when = describe(c.getSurgeryDate());
        String where = c.getHospitalName();
        String what = items.findByCaseIdOrderByItemTypeAscItemNameAsc(c.getId()).stream()
                .map(i -> (i.getQuantity() > 1 ? i.getQuantity() + " × " : "") + i.getItemName()).collect(Collectors.joining(", "));
        String ref = c.getBookingNumber() == null ? c.getCaseNumber() : "%s · %s".formatted(c.getCaseNumber(), c.getBookingNumber());
        Set<String> rep = new LinkedHashSet<>(notify.linkedTo(t, c.getRepId()));
        rep.addAll(notify.user(t, c.getBookedBy()));

        switch (a.type()) {
            case "CASE_BOOKED" -> send(t, notify.withPermission(t, CASE_RESERVE), c, a, NotificationCategory.BOOKINGS, Severity.INFO,
                    "New reservation to allocate: %s".formatted(what), "%s — %s, surgery %s.".formatted(ref, where, when));
            case "DEMAND_RAISED" -> send(t, notify.withPermission(t, DEMAND_FULFIL), c, a, NotificationCategory.ON_DEMAND,
                    Severity.WARNING, "Make ready: %s".formatted(what), "%s — %s".formatted(ref, a.detail()));
            case "KITS_RESERVED" -> {
                send(t, notify.withPermission(t, SET_BUILD), c, a, NotificationCategory.WAREHOUSE, Severity.INFO,
                        "Ready to prepare shipment: %s".formatted(what), "%s — surgery %s at %s.".formatted(ref, when, where));
                bookingReached(t, c, a, rep, BookingStatus.RESERVED, NotificationCategory.RESERVATIONS, Severity.SUCCESS,
                        "Booking %s reserved: all material allocated");
            }
            case "DEMAND_READY" -> send(t, notify.withPermission(t, CASE_RESERVE), c, a, NotificationCategory.ON_DEMAND,
                    Severity.SUCCESS, "Made ready: %s".formatted(what), "%s — %s".formatted(ref, a.detail()));
            case "DEMAND_REJECTED" -> send(t, rep, c, a, NotificationCategory.ON_DEMAND, Severity.CRITICAL,
                    "Cannot supply %s for booking %s".formatted(what, c.getBookingNumber()),
                    "%s The surgery is %s — talk to the hospital.".formatted(a.detail(), when));
            case "SET_BUILD_COMPLETED" -> send(t, notify.withPermission(t, DISPATCH), c, a, NotificationCategory.WAREHOUSE,
                    Severity.INFO, "Ready to ship: %s".formatted(what), "%s — for %s, surgery %s.".formatted(ref, where, when));
            case "DELIVERED" -> bookingReached(t, c, a, rep, BookingStatus.PROVISIONED, NotificationCategory.DELIVERY, Severity.SUCCESS,
                    "Booking %s provisioned: all material delivered");
            case "RETURN_RECEIVED" -> send(t, notify.withPermission(t, RETURN_INSPECT), c, a, NotificationCategory.WAREHOUSE,
                    Severity.INFO, "Returned, to inspect: %s".formatted(what), "%s — %s".formatted(ref, a.detail()));
            case "DISCREPANCIES_RAISED" -> {
                Set<String> who = notify.withPermission(t, PENDING_RESOLVE);
                who.addAll(notify.linkedTo(t, c.getRepId()));
                send(t, who, c, a, NotificationCategory.FINANCE, Severity.WARNING,
                        "Discrepancy on %s".formatted(what), "%s — %s — %s".formatted(ref, where, a.detail()));
            }
            case "INSPECTION_PASSED", "DISCREPANCIES_SETTLED" -> send(t, notify.withPermission(t, INVOICE), c, a,
                    NotificationCategory.FINANCE, Severity.INFO, "Ready to complete: %s".formatted(what), "%s — %s".formatted(ref, a.detail()));
            case "CASE_CANCELLED" -> {
                Set<String> who = new LinkedHashSet<>(rep);
                if (a.from() != null && a.from() != CaseStatus.BOOKED) who.addAll(notify.withPermission(t, CASE_RESERVE, SET_BUILD));
                send(t, who, c, a, NotificationCategory.CANCELLATIONS, Severity.WARNING,
                        "Cancelled: %s".formatted(what), "%s — %s, was %s. %s".formatted(ref, where, when, a.detail()));
            }
            default -> { }
        }
    }

    /** Tells the rep once, when the last item of their booking reaches the status. */
    private void bookingReached(String t, SurgicalCase c, CaseActivity a, Set<String> rep, BookingStatus target,
                                NotificationCategory category, Severity severity, String title) {
        if (c.getBookingId() == null) return;
        List<CaseStatus> statuses = cases.findAll().stream().filter(x -> c.getBookingId().equals(x.getBookingId()))
                .map(SurgicalCase::getStatus).toList();
        if (BookingStatus.of(statuses) != target) return;
        Booking b = bookings.findById(c.getBookingId()).orElse(null);
        if (b == null) return;
        notify.send(t, rep, NotificationService.Draft.of(category, severity, title.formatted(b.getBookingNumber()),
                        "%s, surgery %s.".formatted(b.getHospitalName(), describe(b.getSurgeryDate())), "/bookings/" + b.getId())
                .forBooking(b.getId()).withActor(a.actor()).dedupe("booking-%s:%s".formatted(target, b.getId())));
    }

    private void send(String tenant, Set<String> to, SurgicalCase c, CaseActivity a, NotificationCategory category,
                      Severity severity, String title, String body) {
        notify.send(tenant, to, NotificationService.Draft.of(category, severity, title, body, null)
                .forCase(c.getId(), c.getCaseNumber(), a.type(), a.actor()).forBooking(c.getBookingId()));
    }

    static String describe(LocalDate date) {
        long days = ChronoUnit.DAYS.between(LocalDate.now(), date);
        String rel = days == 0 ? "today" : days == 1 ? "tomorrow" : days < 0 ? "%d days ago".formatted(-days) : "in %d days".formatted(days);
        return "%s (%s)".formatted(DAY.format(date), rel);
    }
}
