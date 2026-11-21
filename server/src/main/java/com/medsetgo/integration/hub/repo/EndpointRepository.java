package com.medsetgo.integration.hub.repo;

import com.medsetgo.integration.hub.model.CanonicalEntity;
import com.medsetgo.integration.hub.model.Direction;
import com.medsetgo.integration.hub.model.IntegrationEndpoint;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.Optional;

public interface EndpointRepository extends JpaRepository<IntegrationEndpoint, String> {

    List<IntegrationEndpoint> findByTenantIdOrderByNameAsc(String tenantId);

    List<IntegrationEndpoint> findByConnectionIdOrderByNameAsc(String connectionId);

    List<IntegrationEndpoint> findByTenantIdAndEntityAndEnabledTrue(String tenantId, CanonicalEntity entity);

    List<IntegrationEndpoint> findByDirectionAndEnabledTrueAndScheduleMinutesGreaterThan(Direction direction, int minutes);

    Optional<IntegrationEndpoint> findByIdAndTenantId(String id, String tenantId);

    long countByTenantId(String tenantId);
}
