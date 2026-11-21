package com.medsetgo.booking;

import com.medsetgo.access.Permission;
import com.medsetgo.access.RequiresPermission;
import com.medsetgo.auth.AuthInterceptor;
import com.medsetgo.auth.CurrentUser;
import com.medsetgo.auth.Principal;
import com.medsetgo.tenant.TenantAdminService;
import jakarta.servlet.http.HttpServletRequest;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

@RestController
public class BookingController {

    private final BookingService bookings;
    private final TenantAdminService tenants;

    public BookingController(BookingService bookings, TenantAdminService tenants) {
        this.bookings = bookings;
        this.tenants = tenants;
    }

    @RequiresPermission(Permission.BOOKING_VIEW)
    @GetMapping("/api/bookings")
    public List<BookingService.BookingView> list() {
        return bookings.list();
    }

    @RequiresPermission(Permission.BOOKING_VIEW)
    @GetMapping("/api/bookings/{id}")
    public BookingService.BookingView get(@PathVariable String id) {
        return bookings.get(id);
    }

    @RequiresPermission(Permission.CASE_BOOK)
    @PostMapping("/api/bookings")
    public BookingService.BookingView create(@RequestBody BookingService.BookingRequest request) {
        return bookings.create(request, CurrentUser.username());
    }

    public record CancelRequest(String reason) {
    }

    @RequiresPermission(Permission.CASE_CANCEL)
    @PostMapping("/api/bookings/{id}/cancel")
    public BookingService.BookingView cancel(@PathVariable String id, @RequestBody(required = false) CancelRequest body) {
        return bookings.cancel(id, body == null ? null : body.reason(), CurrentUser.username());
    }

    // ---------------------------------------------------------------- settings

    public record SettingsRequest(Integer deliveryLeadDays) {
    }

    @RequiresPermission
    @GetMapping("/api/settings/booking")
    public BookingService.SettingsView settings(HttpServletRequest request) {
        return bookings.settings(tenant(request));
    }

    @RequiresPermission(Permission.SETTINGS_MANAGE)
    @PutMapping("/api/settings/booking")
    public BookingService.SettingsView update(HttpServletRequest request, @RequestBody SettingsRequest body) {
        return bookings.updateLeadDays(tenant(request), body.deliveryLeadDays());
    }

    @GetMapping("/api/admin/tenants/{tenantId}/settings/booking")
    public BookingService.SettingsView adminSettings(@PathVariable String tenantId) {
        tenants.get(tenantId);
        return bookings.settings(tenantId);
    }

    @PutMapping("/api/admin/tenants/{tenantId}/settings/booking")
    public BookingService.SettingsView adminUpdate(@PathVariable String tenantId, @RequestBody SettingsRequest body) {
        tenants.get(tenantId);
        return bookings.updateLeadDays(tenantId, body.deliveryLeadDays());
    }

    private static String tenant(HttpServletRequest request) {
        return ((Principal) request.getAttribute(AuthInterceptor.PRINCIPAL_ATTRIBUTE)).tenantId();
    }
}
