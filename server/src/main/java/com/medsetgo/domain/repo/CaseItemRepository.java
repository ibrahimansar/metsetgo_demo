package com.medsetgo.domain.repo;

import com.medsetgo.domain.model.CaseItem;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;

public interface CaseItemRepository extends JpaRepository<CaseItem, String> {

    List<CaseItem> findByCaseIdOrderByItemTypeAscItemNameAsc(String caseId);
}
