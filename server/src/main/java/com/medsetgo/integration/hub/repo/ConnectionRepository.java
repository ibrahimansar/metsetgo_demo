package com.medsetgo.integration.hub.repo;

import com.medsetgo.integration.hub.model.IntegrationConnection;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.Optional;

public interface ConnectionRepository extends JpaRepository<IntegrationConnection, String> {

    List<IntegrationConnection> findByTenantIdOrderByNameAsc(String tenantId);

    Optional<IntegrationConnection> findByIdAndTenantId(String id, String tenantId);

    long countByTenantId(String tenantId);
}
