package com.medsetgo.booking;

import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;

public interface BookingRepository extends JpaRepository<Booking, String> {

    List<Booking> findAllByOrderBySurgeryDateAsc();

    boolean existsByBookingNumber(String bookingNumber);
}
