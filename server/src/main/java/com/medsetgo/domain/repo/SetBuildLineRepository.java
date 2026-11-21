package com.medsetgo.domain.repo;

import com.medsetgo.domain.model.SetBuildLine;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;

public interface SetBuildLineRepository extends JpaRepository<SetBuildLine, String> {

    List<SetBuildLine> findByCaseId(String caseId);
}
