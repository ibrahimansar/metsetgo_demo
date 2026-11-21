package com.medsetgo.currency;

import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

import java.math.RoundingMode;
import java.time.Instant;

/** How one customer handles money: the currency it bills in and how amounts are written. */
@Entity
@Table(name = "currency_settings")
public class CurrencySettings {

    /** One row per customer, keyed by its id. */
    @Id
    private String tenantId;
    /** ISO 4217. Every billable amount is converted to this before it is billed. */
    private String baseCurrency;
    /** BCP 47, e.g. de-DE: decides "1.234,50 €" versus "€1,234.50". */
    private String locale;
    @Enumerated(EnumType.STRING)
    private RoundingMode rounding = RoundingMode.HALF_UP;
    /** Show the source price and rate next to converted lines. */
    private boolean showOriginal = true;
    private Instant updatedAt = Instant.now();
    private String updatedBy;

    protected CurrencySettings() {
    }

    public CurrencySettings(String tenantId, String baseCurrency, String locale) {
        this.tenantId = tenantId;
        this.baseCurrency = baseCurrency;
        this.locale = locale;
    }

    public String getTenantId() { return tenantId; }
    public String getBaseCurrency() { return baseCurrency; }
    public void setBaseCurrency(String baseCurrency) { this.baseCurrency = baseCurrency; }
    public String getLocale() { return locale; }
    public void setLocale(String locale) { this.locale = locale; }
    public RoundingMode getRounding() { return rounding; }
    public void setRounding(RoundingMode rounding) { this.rounding = rounding; }
    public boolean isShowOriginal() { return showOriginal; }
    public void setShowOriginal(boolean showOriginal) { this.showOriginal = showOriginal; }
    public Instant getUpdatedAt() { return updatedAt; }
    public String getUpdatedBy() { return updatedBy; }
    public void touch(String by) { this.updatedAt = Instant.now(); this.updatedBy = by; }
}
