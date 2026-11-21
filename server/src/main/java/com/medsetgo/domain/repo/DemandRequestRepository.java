package com.medsetgo.domain.repo;

import com.medsetgo.domain.model.DemandRequest;
import com.medsetgo.domain.model.DemandStatus;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;

public interface DemandRequestRepository extends JpaRepository<DemandRequest, String> {

    List<DemandRequest> findByCaseIdOrderByRaisedAtAsc(String caseId);

    List<DemandRequest> findByCaseIdAndStatusIn(String caseId, List<DemandStatus> statuses);

    List<DemandRequest> findByStatusInOrderBySurgeryDateAsc(List<DemandStatus> statuses);

    List<DemandRequest> findAllByOrderBySurgeryDateAsc();
}
