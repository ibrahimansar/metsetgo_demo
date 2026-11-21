package com.medsetgo.domain.model;

import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

import java.math.BigDecimal;
import java.util.UUID;

/**
 * What we tell the finance system to charge for. MedsetGo decides what is
 * billable; it never creates the invoice itself.
 */
@Entity
@Table(name = "billable_usage")
public class BillableUsage implements com.medsetgo.tenant.TenantOwned {

    public enum Kind {
        IMPLANT_CONSUMED,
        MISSING_CHARGE,
        DAMAGE_CHARGE
    }

    /** Owning customer. Hibernate filters every query and stamps every insert with it. */
    @org.hibernate.annotations.TenantId
    @jakarta.persistence.Column(name = "tenant_id", nullable = false, updatable = false)
    private String tenantId;

    @Id
    private String id = UUID.randomUUID().toString();

    private String caseId;
    private String materialId;
    private String description;
    private int quantity;
    private BigDecimal unitPrice = BigDecimal.ZERO;

    @Enumerated(EnumType.STRING)
    private Kind kind;

    /** The customer's base currency at the time: unitPrice is in it. */
    private String currency;
    /** What the catalogue said, before conversion — kept so a converted invoice line can be explained. */
    private String sourceCurrency;
    private BigDecimal sourceUnitPrice;
    @jakarta.persistence.Column(precision = 24, scale = 10)
    private BigDecimal exchangeRate;

    protected BillableUsage() {
    }

    public BillableUsage(String caseId, String materialId, String description, int quantity,
                         BigDecimal unitPrice, Kind kind) {
        this.caseId = caseId;
        this.materialId = materialId;
        this.description = description;
        this.quantity = quantity;
        this.unitPrice = unitPrice == null ? BigDecimal.ZERO : unitPrice;
        this.kind = kind;
    }

    public BillableUsage priced(com.medsetgo.currency.CurrencyService.Converted price) {
        this.unitPrice = price.amount();
        this.currency = price.currency();
        this.sourceCurrency = price.sourceCurrency();
        this.sourceUnitPrice = price.sourceAmount();
        this.exchangeRate = price.rate();
        return this;
    }

    public String getCurrency() { return currency; }
    public String getSourceCurrency() { return sourceCurrency; }
    public BigDecimal getSourceUnitPrice() { return sourceUnitPrice; }
    public BigDecimal getExchangeRate() { return exchangeRate; }

    public BigDecimal getLineTotal() {
        return unitPrice.multiply(BigDecimal.valueOf(quantity));
    }

    public String getId() { return id; }
    public String getCaseId() { return caseId; }
    public String getMaterialId() { return materialId; }
    public String getDescription() { return description; }
    public int getQuantity() { return quantity; }
    public BigDecimal getUnitPrice() { return unitPrice; }
    public Kind getKind() { return kind; }

    @Override
    public String getTenantId() { return tenantId; }
}
