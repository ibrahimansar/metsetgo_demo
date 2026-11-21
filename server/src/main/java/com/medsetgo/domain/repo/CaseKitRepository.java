package com.medsetgo.domain.repo;

import com.medsetgo.domain.model.CaseKit;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;

public interface CaseKitRepository extends JpaRepository<CaseKit, String> {

    List<CaseKit> findByCaseIdOrderByKitTemplateIdAscSequenceAsc(String caseId);
}
