package com.medsetgo.domain.repo;

import com.medsetgo.domain.model.BillableUsage;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;

public interface BillableUsageRepository extends JpaRepository<BillableUsage, String> {

    List<BillableUsage> findByCaseId(String caseId);
}
