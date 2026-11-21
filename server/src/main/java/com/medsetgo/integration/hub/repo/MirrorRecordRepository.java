package com.medsetgo.integration.hub.repo;

import com.medsetgo.integration.hub.model.CanonicalEntity;
import com.medsetgo.integration.hub.model.MirrorRecord;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;

import java.util.List;

public interface MirrorRecordRepository extends JpaRepository<MirrorRecord, String> {

    List<MirrorRecord> findByTenantIdAndEntityOrderByExternalIdAsc(String tenantId, CanonicalEntity entity);

    List<MirrorRecord> findByTenantIdAndEntityAndEndpointId(String tenantId, CanonicalEntity entity, String endpointId);

    long countByTenantIdAndEntity(String tenantId, CanonicalEntity entity);

    @Modifying
    @Query("delete from MirrorRecord m where m.endpointId = :endpointId")
    int deleteByEndpointId(String endpointId);
}
