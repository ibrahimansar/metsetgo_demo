package com.medsetgo.domain.repo;

import com.medsetgo.domain.model.Reservation;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;

public interface ReservationRepository extends JpaRepository<Reservation, String> {

    List<Reservation> findByKitInstanceIdAndStatusNot(String kitInstanceId, Reservation.Status status);

    List<Reservation> findByCaseId(String caseId);
}
