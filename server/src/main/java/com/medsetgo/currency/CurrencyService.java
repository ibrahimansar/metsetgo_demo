package com.medsetgo.currency;

import com.medsetgo.api.error.ApiErrors;
import com.medsetgo.audit.AuditAction;
import com.medsetgo.audit.AuditService;
import com.medsetgo.audit.Changes;
import com.medsetgo.auth.CurrentUser;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.Instant;
import java.util.Currency;
import java.util.IllformedLocaleException;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.stream.Collectors;

/**
 * Per-customer currency: the base currency everything is billed in, how money
 * is written, and manual exchange rates for prices that arrive in another
 * currency (an SAP price list in EUR, a US subsidiary's catalogue in USD).
 *
 * A missing rate is an error, never a silent 1:1 — billing a hospital 3,200
 * rupees for a 3,200-euro implant is the failure this exists to prevent.
 */
@Service
public class CurrencyService {

    /** Commonly used currencies, offered first; any valid ISO 4217 code is accepted. */
    static final List<String> COMMON = List.of("INR", "EUR", "USD", "GBP", "CHF", "JPY", "CNY", "AUD", "CAD", "SGD", "AED", "SAR",
            "SEK", "NOK", "DKK", "PLN", "CZK", "HUF", "BRL", "MXN", "ZAR", "KRW", "HKD", "NZD", "TRY", "THB", "MYR", "IDR");

    static final List<String> LOCALES = List.of("en-IN", "hi-IN", "en-US", "en-GB", "de-DE", "de-CH", "de-AT", "fr-FR", "fr-CH",
            "it-IT", "es-ES", "nl-NL", "pt-BR", "sv-SE", "da-DK", "pl-PL", "ja-JP", "zh-CN", "en-AU", "en-SG", "ar-AE", "en-CA");

    /**
     * Withdrawn currencies (the pre-euro ones, redenominations) and fund or
     * accounting units. They are valid ISO 4217 codes, but nobody invoices in
     * them, so they are neither offered nor accepted.
     */
    static final java.util.Set<String> NOT_FOR_BILLING = java.util.Set.of(
            "ADP", "AFA", "ATS", "AYM", "AZM", "BEF", "BGL", "BYB", "BYR", "CSD", "CYP", "DEM", "EEK", "ESP", "FIM", "FRF",
            "GHC", "GRD", "GWP", "IEP", "ITL", "LTL", "LUF", "LVL", "MGF", "MRO", "MTL", "MZM", "NLG", "PTE", "ROL", "RUR",
            "SDD", "SIT", "SKK", "SLL", "SRG", "STD", "TMM", "TPE", "TRL", "VEB", "VEF", "YUM", "ZMK", "ZWD", "ZWN", "ZWR",
            "ZWL", "HRK", "CUC", "BOV", "CHE", "CHW", "CLF", "COU", "MXV", "USN", "USS", "UYI", "XAD", "XSU", "XUA", "XDR");

    static boolean billable(Currency c) {
        return c.getDefaultFractionDigits() >= 0 && !NOT_FOR_BILLING.contains(c.getCurrencyCode())
                && !c.getDisplayName(Locale.ENGLISH).matches(".*\\(\\d{4}.*");
    }

    private final CurrencySettingsRepository settings;
    private final ExchangeRateRepository rates;
    private final AuditService audit;
    private final String defaultCurrency;
    private final String defaultLocale;

    public CurrencyService(CurrencySettingsRepository settings, ExchangeRateRepository rates, AuditService audit,
                           @Value("${medsetgo.currency.default-currency:INR}") String defaultCurrency,
                           @Value("${medsetgo.currency.default-locale:en-IN}") String defaultLocale) {
        this.settings = settings;
        this.rates = rates;
        this.audit = audit;
        this.defaultCurrency = defaultCurrency;
        this.defaultLocale = defaultLocale;
    }

    // ------------------------------------------------------------------ views

    public record CurrencyInfo(String code, String name, String symbol, int decimals) {
        static CurrencyInfo of(String code) {
            Currency c = Currency.getInstance(code);
            return new CurrencyInfo(code, c.getDisplayName(Locale.ENGLISH), c.getSymbol(Locale.ENGLISH), Math.max(0, c.getDefaultFractionDigits()));
        }
    }

    public record LocaleInfo(String tag, String name, String sample) {
    }

    public record Catalog(List<CurrencyInfo> common, List<CurrencyInfo> all, List<LocaleInfo> locales, List<String> roundingModes) {
    }

    public record RateView(String currency, String name, BigDecimal rate, BigDecimal inverse, Instant updatedAt, String updatedBy) {
    }

    public record SettingsView(String baseCurrency, String baseName, String symbol, int decimals, String locale, String rounding,
                               boolean showOriginal, List<RateView> rates, Instant updatedAt, String updatedBy) {
    }

    public record SettingsRequest(String baseCurrency, String locale, String rounding, Boolean showOriginal) {
    }

    public Catalog catalog() {
        List<CurrencyInfo> all = Currency.getAvailableCurrencies().stream()
                .filter(CurrencyService::billable)
                .map(Currency::getCurrencyCode).sorted().map(CurrencyInfo::of).toList();
        List<LocaleInfo> locales = LOCALES.stream().map(tag -> {
            Locale l = Locale.forLanguageTag(tag);
            java.text.NumberFormat f = java.text.NumberFormat.getNumberInstance(l);
            f.setMinimumFractionDigits(2);
            return new LocaleInfo(tag, l.getDisplayName(Locale.ENGLISH), f.format(1234567.5));
        }).toList();
        return new Catalog(COMMON.stream().map(CurrencyInfo::of).toList(), all, locales,
                List.of("HALF_UP", "HALF_EVEN", "UP", "DOWN"));
    }

    public SettingsView view(String tenantId) {
        CurrencySettings s = settingsOf(tenantId);
        CurrencyInfo base = CurrencyInfo.of(s.getBaseCurrency());
        List<RateView> list = rates.findByTenantIdOrderByCurrencyAsc(tenantId).stream()
                .map(r -> new RateView(r.getCurrency(), CurrencyInfo.of(r.getCurrency()).name(), r.getRate(),
                        BigDecimal.ONE.divide(r.getRate(), 8, RoundingMode.HALF_UP).stripTrailingZeros(), r.getUpdatedAt(), r.getUpdatedBy()))
                .toList();
        return new SettingsView(base.code(), base.name(), base.symbol(), base.decimals(), s.getLocale(), s.getRounding().name(),
                s.isShowOriginal(), list, s.getUpdatedAt(), s.getUpdatedBy());
    }

    public CurrencySettings settingsOf(String tenantId) {
        return settings.findById(tenantId).orElseGet(() -> new CurrencySettings(tenantId, defaultCurrency, defaultLocale));
    }

    // ---------------------------------------------------------------- writing

    @Transactional
    public SettingsView update(String tenantId, SettingsRequest r) {
        CurrencySettings s = settings.findById(tenantId).orElseGet(() -> new CurrencySettings(tenantId, defaultCurrency, defaultLocale));
        String baseBefore = s.getBaseCurrency();
        String localeBefore = s.getLocale();
        RoundingMode roundingBefore = s.getRounding();
        boolean showBefore = s.isShowOriginal();

        if (r.baseCurrency() != null) s.setBaseCurrency(requireCurrency(r.baseCurrency()));
        if (r.locale() != null) s.setLocale(requireLocale(r.locale()));
        if (r.rounding() != null) {
            try {
                s.setRounding(RoundingMode.valueOf(r.rounding()));
            } catch (IllegalArgumentException e) {
                throw new ApiErrors.BadRequest("Unknown rounding mode " + r.rounding());
            }
        }
        if (r.showOriginal() != null) s.setShowOriginal(r.showOriginal());
        s.touch(CurrentUser.username());
        settings.save(s);

        Changes changes = Changes.start().field("baseCurrency", baseBefore, s.getBaseCurrency()).field("locale", localeBefore, s.getLocale())
                .field("rounding", roundingBefore, s.getRounding()).field("showOriginal", showBefore, s.isShowOriginal());
        if (!baseBefore.equals(s.getBaseCurrency())) {
            // Every rate was "1 X = n old-base": none of them means anything against the new base.
            List<ExchangeRate> old = rates.findByTenantIdOrderByCurrencyAsc(tenantId);
            if (!old.isEmpty()) {
                changes.note("exchangeRates", "cleared %d rate(s) quoted against %s".formatted(old.size(), baseBefore));
                rates.deleteAll(old);
            }
        }
        if (!changes.isEmpty()) {
            audit.record(tenantId, AuditAction.CURRENCY_SETTINGS_CHANGED, AuditService.Target.of("SETTINGS", "currency", "Currency"),
                    "Changed currency settings", changes);
        }
        return view(tenantId);
    }

    @Transactional
    public SettingsView setRate(String tenantId, String currency, BigDecimal rate) {
        String code = requireCurrency(currency);
        String base = settingsOf(tenantId).getBaseCurrency();
        if (code.equals(base)) throw new ApiErrors.BadRequest("%s is the base currency; it has no rate".formatted(code));
        if (rate == null || rate.signum() <= 0) throw new ApiErrors.BadRequest("A rate must be greater than zero");
        if (rate.scale() > 10 || rate.precision() - rate.scale() > 12) throw new ApiErrors.BadRequest("That rate is out of range");
        Optional<ExchangeRate> existing = rates.findById(ExchangeRate.key(tenantId, code));
        BigDecimal before = existing.map(ExchangeRate::getRate).orElse(null);
        ExchangeRate r = existing.orElseGet(() -> new ExchangeRate(tenantId, code, rate, CurrentUser.username()));
        r.setRate(rate, CurrentUser.username());
        rates.save(r);
        audit.record(tenantId, AuditAction.EXCHANGE_RATE_SET, AuditService.Target.of("EXCHANGE_RATE", code, "%s → %s".formatted(code, base)),
                "1 %s = %s %s".formatted(code, rate.stripTrailingZeros().toPlainString(), base),
                Changes.start().field("rate", before == null ? null : before.stripTrailingZeros().toPlainString(), rate.stripTrailingZeros().toPlainString()));
        return view(tenantId);
    }

    @Transactional
    public SettingsView removeRate(String tenantId, String currency) {
        String code = currency == null ? "" : currency.trim().toUpperCase(Locale.ROOT);
        ExchangeRate r = rates.findById(ExchangeRate.key(tenantId, code))
                .orElseThrow(() -> new ApiErrors.NotFound("No rate for " + code));
        rates.delete(r);
        audit.record(tenantId, AuditAction.EXCHANGE_RATE_REMOVED, AuditService.Target.of("EXCHANGE_RATE", code, code),
                "Removed the %s rate".formatted(code),
                Changes.start().field("rate", r.getRate().stripTrailingZeros().toPlainString(), null));
        return view(tenantId);
    }

    /** First-boot defaults for a customer, without an audit trail of their own. */
    @Transactional
    public void seed(String tenantId, String base, String locale, Map<String, BigDecimal> seededRates) {
        if (settings.existsById(tenantId)) return;
        settings.save(new CurrencySettings(tenantId, requireCurrency(base), requireLocale(locale)));
        seededRates.forEach((code, rate) -> rates.save(new ExchangeRate(tenantId, requireCurrency(code), rate, "system")));
    }

    // ------------------------------------------------------------- conversion

    /** A price after conversion: what is billed, and what it was converted from. */
    public record Converted(BigDecimal amount, String currency, BigDecimal sourceAmount, String sourceCurrency, BigDecimal rate) {
        public boolean converted() {
            return !currency.equals(sourceCurrency);
        }
    }

    /**
     * Converts a unit price into the customer's base currency, rounded to the
     * base currency's minor unit. No currency on the source means "already base".
     */
    public Converted toBase(String tenantId, BigDecimal amount, String sourceCurrency) {
        CurrencySettings s = settingsOf(tenantId);
        String base = s.getBaseCurrency();
        int decimals = Math.max(0, Currency.getInstance(base).getDefaultFractionDigits());
        BigDecimal value = amount == null ? BigDecimal.ZERO : amount;
        String from = sourceCurrency == null || sourceCurrency.isBlank() ? base : sourceCurrency.trim().toUpperCase(Locale.ROOT);
        if (from.equals(base)) {
            return new Converted(value.setScale(decimals, s.getRounding()), base, value, base, BigDecimal.ONE);
        }
        ExchangeRate rate = rates.findById(ExchangeRate.key(tenantId, from)).orElseThrow(() -> new IllegalStateException(
                "No exchange rate from %s to %s is configured for this customer. Add one under Settings → Currency.".formatted(from, base)));
        return new Converted(value.multiply(rate.getRate()).setScale(decimals, s.getRounding()), base, value, from, rate.getRate());
    }

    public String baseCurrency(String tenantId) {
        return settingsOf(tenantId).getBaseCurrency();
    }

    static String requireCurrency(String code) {
        String c = code == null ? "" : code.trim().toUpperCase(Locale.ROOT);
        try {
            Currency currency = Currency.getInstance(c);
            if (!billable(currency)) {
                throw new ApiErrors.BadRequest("%s (%s) is withdrawn or not a trading currency".formatted(c, currency.getDisplayName(Locale.ENGLISH)));
            }
            return currency.getCurrencyCode();
        } catch (IllegalArgumentException e) {
            throw new ApiErrors.BadRequest("'%s' is not an ISO 4217 currency code".formatted(code));
        }
    }

    static String requireLocale(String tag) {
        try {
            Locale l = new Locale.Builder().setLanguageTag(tag == null ? "" : tag.trim()).build();
            if (l.getLanguage().isEmpty() || l.getCountry().isEmpty()) throw new IllformedLocaleException();
            return l.toLanguageTag();
        } catch (IllformedLocaleException e) {
            throw new ApiErrors.BadRequest("'%s' is not a locale like en-IN or de-DE".formatted(tag));
        }
    }

    static List<String> codes(List<CurrencyInfo> list) {
        return list.stream().map(CurrencyInfo::code).collect(Collectors.toList());
    }
}
