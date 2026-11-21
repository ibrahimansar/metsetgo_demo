package com.medsetgo.currency;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

import java.math.BigDecimal;
import java.time.Instant;

/** 1 unit of {@code currency} = {@code rate} units of the customer's base currency. */
@Entity
@Table(name = "exchange_rate")
public class ExchangeRate {

    @Id
    private String id;
    private String tenantId;
    private String currency;
    @Column(precision = 24, scale = 10)
    private BigDecimal rate;
    private Instant updatedAt = Instant.now();
    private String updatedBy;

    protected ExchangeRate() {
    }

    public ExchangeRate(String tenantId, String currency, BigDecimal rate, String by) {
        this.id = key(tenantId, currency);
        this.tenantId = tenantId;
        this.currency = currency;
        this.rate = rate;
        this.updatedBy = by;
    }

    public static String key(String tenantId, String currency) {
        return tenantId + ":" + currency;
    }

    public String getId() { return id; }
    public String getTenantId() { return tenantId; }
    public String getCurrency() { return currency; }
    public BigDecimal getRate() { return rate; }
    public void setRate(BigDecimal rate, String by) { this.rate = rate; this.updatedAt = Instant.now(); this.updatedBy = by; }
    public Instant getUpdatedAt() { return updatedAt; }
    public String getUpdatedBy() { return updatedBy; }
}
