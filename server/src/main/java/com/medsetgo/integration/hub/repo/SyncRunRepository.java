package com.medsetgo.integration.hub.repo;

import com.medsetgo.integration.hub.model.SyncRun;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;

public interface SyncRunRepository extends JpaRepository<SyncRun, String> {

    List<SyncRun> findByTenantIdOrderByStartedAtDesc(String tenantId, Pageable page);

    List<SyncRun> findByEndpointIdOrderByStartedAtDesc(String endpointId, Pageable page);
}
