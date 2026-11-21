package com.medsetgo.domain.repo;

import com.medsetgo.domain.model.PendingReservation;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;

public interface PendingReservationRepository extends JpaRepository<PendingReservation, String> {

    List<PendingReservation> findByCaseId(String caseId);

    List<PendingReservation> findByCaseKitId(String caseKitId);

    List<PendingReservation> findByStatusNotOrderByRaisedAtAsc(PendingReservation.Status status);

    List<PendingReservation> findAllByOrderByRaisedAtDesc();
}
