package com.medsetgo.integration.hub.repo;

import com.medsetgo.integration.hub.model.CapabilityBinding;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;

public interface CapabilityBindingRepository extends JpaRepository<CapabilityBinding, String> {

    List<CapabilityBinding> findByTenantId(String tenantId);
}
