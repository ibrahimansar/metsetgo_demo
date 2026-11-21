package com.medsetgo.auth;

import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;

public interface UserAccountRepository extends JpaRepository<UserAccount, String> {

    List<UserAccount> findByTenantIdOrderByUsernameAsc(String tenantId);

    long countByTenantId(String tenantId);
}
