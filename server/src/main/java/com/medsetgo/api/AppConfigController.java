package com.medsetgo.api;

import com.medsetgo.domain.model.CaseStatus;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.Arrays;
import java.util.List;

/** What the client needs to know about how this instance is configured. */
@com.medsetgo.access.RequiresPermission
@RestController
@RequestMapping("/api/config")
public class AppConfigController {

    private final boolean demoControlsEnabled;
    private final com.medsetgo.currency.CurrencyService currency;
    private final com.medsetgo.booking.BookingService bookings;

    public AppConfigController(
            @Value("${medsetgo.demo.allow-status-override:false}") boolean demoControlsEnabled,
            com.medsetgo.currency.CurrencyService currency, com.medsetgo.booking.BookingService bookings) {
        this.demoControlsEnabled = demoControlsEnabled;
        this.currency = currency;
        this.bookings = bookings;
    }

    /** How this customer writes money; the client formats every amount with it. */
    public record Money(String currency, String symbol, int decimals, String locale, boolean showOriginal) {
    }

    @GetMapping
    public Response config() {
        com.medsetgo.currency.CurrencyService.SettingsView c = currency.view(com.medsetgo.tenant.TenantContext.current());
        return new Response(
                demoControlsEnabled,
                new Money(c.baseCurrency(), c.symbol(), c.decimals(), c.locale(), c.showOriginal()),
                bookings.leadDays(),
                Arrays.stream(CaseStatus.values())
                        .map(s -> new StatusOption(s.name(), s.getDescription()))
                        .toList());
    }

    public record StatusOption(String value, String description) {
    }

    /** deliveryLeadDays: a new booking proposes delivery this many days before surgery. */
    public record Response(boolean demoControlsEnabled, Money money, int deliveryLeadDays, List<StatusOption> statuses) {
    }
}
