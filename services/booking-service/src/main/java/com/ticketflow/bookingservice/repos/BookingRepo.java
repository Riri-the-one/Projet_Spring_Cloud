package com.ticketflow.bookingservice.repos;

import com.ticketflow.bookingservice.entities.Booking;
import com.ticketflow.bookingservice.entities.BookingStatus;

import jakarta.persistence.LockModeType;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.time.Instant;
import java.util.Collection;
import java.util.List;
import java.util.Optional;

public interface BookingRepo
        extends JpaRepository<Booking, Long> {

    List<Booking> findByCustomerIdOrderByCreatedAtDescIdDesc(
            Long customerId
    );

    List<Booking> findAllByOrderByCreatedAtDescIdDesc();

    List<Booking> findByEventIdInOrderByCreatedAtDescIdDesc(
            Collection<Long> eventIds
    );

    Optional<Booking> findByCustomerIdAndIdempotencyKey(
            Long customerId,
            String idempotencyKey
    );

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("SELECT b FROM Booking b WHERE b.id = :id")
    Optional<Booking> findByIdForUpdate(
            @Param("id") Long id
    );

    @Query("""
            SELECT b.id FROM Booking b
            WHERE b.status = :status
            AND b.expiresAt <= :now
            """)
    List<Long> findExpiredBookingIds(
            @Param("status") BookingStatus status,
            @Param("now") Instant now
    );

    @Query("""
            SELECT b.id FROM Booking b
            WHERE b.releasePending = true
            """)
    List<Long> findPendingReleaseIds();
}