package com.medsetgo.domain.repo;

import com.medsetgo.domain.model.SurgicalCase;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;

public interface SurgicalCaseRepository extends JpaRepository<SurgicalCase, String> {

    List<SurgicalCase> findAllByOrderBySurgeryDateAsc();

    List<SurgicalCase> findByStatusInOrderBySurgeryDateAsc(List<com.medsetgo.domain.model.CaseStatus> statuses);

    boolean existsByCaseNumber(String caseNumber);
}
