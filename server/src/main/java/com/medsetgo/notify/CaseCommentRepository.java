package com.medsetgo.notify;

import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;

public interface CaseCommentRepository extends JpaRepository<CaseComment, String> {

    List<CaseComment> findByCaseIdOrderByCreatedAtAsc(String caseId);
}
