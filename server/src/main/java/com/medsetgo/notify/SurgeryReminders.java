package com.medsetgo.notify;

import com.medsetgo.domain.model.CaseStatus;
import com.medsetgo.domain.model.DemandRequest;
import com.medsetgo.domain.model.SurgicalCase;
import com.medsetgo.domain.repo.DemandRequestRepository;
import com.medsetgo.domain.repo.SurgicalCaseRepository;
import com.medsetgo.tenant.Tenant;
import com.medsetgo.tenant.TenantContext;
import com.medsetgo.tenant.TenantRepository;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.core.annotation.Order;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import java.time.LocalDate;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.Set;

import static com.medsetgo.access.Permission.CASE_RESERVE;
import static com.medsetgo.access.Permission.DEMAND_FULFIL;
import static com.medsetgo.access.Permission.DISPATCH;
import static com.medsetgo.access.Permission.SET_BUILD;

/**
 * Looks ahead, hourly, for surgeries whose trays are not where they should be:
 * nothing reserved two days out, not dispatched the day before, a short item
 * still not ready. Each reminder goes once per case, state and day.
 */
@Component
@Order(10)
public class SurgeryReminders implements ApplicationRunner {

    static final int RESERVE_DAYS = 3;
    static final int DISPATCH_DAYS = 1;

    private final TenantRepository tenants;
    private final SurgicalCaseRepository cases;
    private final DemandRequestRepository demands;
    private final NotificationService notify;

    public SurgeryReminders(TenantRepository tenants, SurgicalCaseRepository cases, DemandRequestRepository demands,
                            NotificationService notify) {
        this.tenants = tenants;
        this.cases = cases;
        this.demands = demands;
        this.notify = notify;
    }

    @Override
    public void run(ApplicationArguments args) {
        runAll();
    }

    @Scheduled(cron = "${medsetgo.notifications.reminder-cron:0 5 * * * *}")
    public int runAll() {
        int sent = 0;
        for (Tenant tenant : tenants.findAll()) {
            if (!tenant.isActive()) continue;
            sent += TenantContext.callAs(tenant.getId(), () -> run(tenant.getId()));
        }
        return sent;
    }

    int run(String tenantId) {
        int sent = 0;
        LocalDate today = LocalDate.now();
        for (SurgicalCase c : cases.findByStatusInOrderBySurgeryDateAsc(List.of(
                CaseStatus.BOOKED, CaseStatus.RESERVED, CaseStatus.IN_SET_BUILD, CaseStatus.READY_FOR_DISPATCH))) {
            long days = ChronoUnit.DAYS.between(today, c.getSurgeryDate());
            if (days < 0) continue;
            String when = CaseNotificationRules.describe(c.getSurgeryDate());
            Set<String> who;
            String title;
            if (c.getStatus() == CaseStatus.BOOKED && days <= RESERVE_DAYS) {
                who = notify.withPermission(tenantId, CASE_RESERVE);
                title = "Surgery %s and nothing reserved: %s".formatted(rel(days), c.getCaseNumber());
            } else if (c.getStatus() != CaseStatus.BOOKED && days <= DISPATCH_DAYS) {
                who = notify.withPermission(tenantId, SET_BUILD, DISPATCH);
                title = "Surgery %s and not dispatched: %s".formatted(rel(days), c.getCaseNumber());
            } else {
                continue;
            }
            who.addAll(notify.linkedTo(tenantId, c.getRepId()));
            sent += notify.send(tenantId, who, NotificationService.Draft.of(NotificationCategory.REMINDERS,
                            days <= 1 ? Severity.CRITICAL : Severity.WARNING, title,
                            "%s, %s. Status: %s.".formatted(c.getHospitalName(), when, c.getStatus().getDescription()), null)
                    .forCase(c.getId(), c.getCaseNumber(), "REMINDER", "reminders").forBooking(c.getBookingId())
                    .dedupe("remind:%s:%s:%s".formatted(c.getId(), c.getStatus(), today)));
        }
        for (DemandRequest d : demands.findAll()) {
            if (d.getStatus().isSettled()) continue;
            long days = ChronoUnit.DAYS.between(today, d.getSurgeryDate());
            if (days < 0 || days > RESERVE_DAYS) continue;
            sent += notify.send(tenantId, notify.withPermission(tenantId, DEMAND_FULFIL), NotificationService.Draft.of(
                            NotificationCategory.REMINDERS, days <= 1 ? Severity.CRITICAL : Severity.WARNING,
                            "Still not ready, surgery %s: %s".formatted(rel(days), d.getItemName()),
                            "%d x %s for %s at %s.".formatted(d.getShortQuantity(), d.getItemName(), d.getCaseNumber(), d.getHospitalName()), null)
                    .forCase(d.getCaseId(), d.getCaseNumber(), "REMINDER", "reminders")
                    .dedupe("remind-demand:%s:%s".formatted(d.getId(), today)));
        }
        return sent;
    }

    private static String rel(long days) {
        return days == 0 ? "today" : days == 1 ? "tomorrow" : "in %d days".formatted(days);
    }
}
