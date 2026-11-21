package com.medsetgo.domain.repo;

import com.medsetgo.domain.model.InspectionLine;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;

public interface InspectionLineRepository extends JpaRepository<InspectionLine, String> {

    List<InspectionLine> findByCaseId(String caseId);
}
