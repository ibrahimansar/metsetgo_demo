package com.medsetgo.audit;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.JpaSpecificationExecutor;

/** Read and append only: nothing here updates or deletes, and nothing should. */
public interface AuditRepository extends JpaRepository<AuditEntry, String>, JpaSpecificationExecutor<AuditEntry> {
}
