package com.medsetgo.domain.repo;

import com.medsetgo.domain.model.KitInstance;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;

public interface KitInstanceRepository extends JpaRepository<KitInstance, String> {

    List<KitInstance> findByKitTemplateId(String kitTemplateId);

    List<KitInstance> findAllByOrderBySerialNumberAsc();
}
