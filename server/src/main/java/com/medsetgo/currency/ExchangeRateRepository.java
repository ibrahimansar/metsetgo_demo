package com.medsetgo.currency;

import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;

public interface ExchangeRateRepository extends JpaRepository<ExchangeRate, String> {

    List<ExchangeRate> findByTenantIdOrderByCurrencyAsc(String tenantId);

    void deleteByTenantId(String tenantId);
}
