package com.ticketflow.paymentservice.repos;

import com.ticketflow.paymentservice.entities.Payment;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.Optional;

public interface PaymentRepo extends JpaRepository<Payment, Long> {

    @org.springframework.data.jpa.repository.Lock(jakarta.persistence.LockModeType.PESSIMISTIC_WRITE)
    Optional<Payment> findByIdAndBookingId(Long id, Long bookingId);

    Optional<Payment> findByBookingId(Long bookingId);

}