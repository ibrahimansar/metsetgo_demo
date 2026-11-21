package com.medsetgo.access;

import org.springframework.data.jpa.repository.JpaRepository;

import java.util.Collection;
import java.util.List;
import java.util.Optional;

public interface TenantRoleRepository extends JpaRepository<TenantRole, String> {

    List<TenantRole> findByTenantIdOrderByNameAsc(String tenantId);

    List<TenantRole> findByTenantIdAndIdIn(String tenantId, Collection<String> ids);

    Optional<TenantRole> findByIdAndTenantId(String id, String tenantId);

    Optional<TenantRole> findByTenantIdAndRoleKey(String tenantId, String roleKey);

    boolean existsByTenantIdAndRoleKey(String tenantId, String roleKey);
}
