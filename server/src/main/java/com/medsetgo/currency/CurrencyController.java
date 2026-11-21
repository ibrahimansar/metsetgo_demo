package com.medsetgo.currency;

import com.medsetgo.access.Permission;
import com.medsetgo.access.RequiresPermission;
import com.medsetgo.auth.AuthInterceptor;
import com.medsetgo.auth.Principal;
import com.medsetgo.tenant.TenantAdminService;
import jakarta.servlet.http.HttpServletRequest;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RestController;

import java.math.BigDecimal;

/** Currency settings: by the customer (with "Manage settings") or by the platform admin for any customer. */
@RestController
public class CurrencyController {

    private final CurrencyService currency;
    private final TenantAdminService tenants;

    public CurrencyController(CurrencyService currency, TenantAdminService tenants) {
        this.currency = currency;
        this.tenants = tenants;
    }

    public record RateRequest(BigDecimal rate) {
    }

    private static String tenant(HttpServletRequest request) {
        return ((Principal) request.getAttribute(AuthInterceptor.PRINCIPAL_ATTRIBUTE)).tenantId();
    }

    // -------------------------------------------------------------- customer

    @RequiresPermission
    @GetMapping("/api/settings/currency/catalog")
    public CurrencyService.Catalog catalog() {
        return currency.catalog();
    }

    /** Readable by every user: the app needs it to write amounts. */
    @RequiresPermission
    @GetMapping("/api/settings/currency")
    public CurrencyService.SettingsView get(HttpServletRequest request) {
        return currency.view(tenant(request));
    }

    @RequiresPermission(Permission.SETTINGS_MANAGE)
    @PutMapping("/api/settings/currency")
    public CurrencyService.SettingsView update(HttpServletRequest request, @RequestBody CurrencyService.SettingsRequest body) {
        return currency.update(tenant(request), body);
    }

    @RequiresPermission(Permission.SETTINGS_MANAGE)
    @PutMapping("/api/settings/currency/rates/{code}")
    public CurrencyService.SettingsView setRate(HttpServletRequest request, @PathVariable String code, @RequestBody RateRequest body) {
        return currency.setRate(tenant(request), code, body.rate());
    }

    @RequiresPermission(Permission.SETTINGS_MANAGE)
    @DeleteMapping("/api/settings/currency/rates/{code}")
    public CurrencyService.SettingsView removeRate(HttpServletRequest request, @PathVariable String code) {
        return currency.removeRate(tenant(request), code);
    }

    // ----------------------------------------------------------------- admin

    @GetMapping("/api/admin/currency/catalog")
    public CurrencyService.Catalog adminCatalog() {
        return currency.catalog();
    }

    @GetMapping("/api/admin/tenants/{tenantId}/settings/currency")
    public CurrencyService.SettingsView adminGet(@PathVariable String tenantId) {
        tenants.get(tenantId);
        return currency.view(tenantId);
    }

    @PutMapping("/api/admin/tenants/{tenantId}/settings/currency")
    public CurrencyService.SettingsView adminUpdate(@PathVariable String tenantId, @RequestBody CurrencyService.SettingsRequest body) {
        tenants.get(tenantId);
        return currency.update(tenantId, body);
    }

    @PutMapping("/api/admin/tenants/{tenantId}/settings/currency/rates/{code}")
    public CurrencyService.SettingsView adminSetRate(@PathVariable String tenantId, @PathVariable String code, @RequestBody RateRequest body) {
        tenants.get(tenantId);
        return currency.setRate(tenantId, code, body.rate());
    }

    @DeleteMapping("/api/admin/tenants/{tenantId}/settings/currency/rates/{code}")
    public CurrencyService.SettingsView adminRemoveRate(@PathVariable String tenantId, @PathVariable String code) {
        tenants.get(tenantId);
        return currency.removeRate(tenantId, code);
    }
}
