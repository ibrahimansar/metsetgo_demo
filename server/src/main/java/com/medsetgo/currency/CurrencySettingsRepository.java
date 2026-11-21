package com.medsetgo.currency;

import org.springframework.data.jpa.repository.JpaRepository;

public interface CurrencySettingsRepository extends JpaRepository<CurrencySettings, String> {
}
