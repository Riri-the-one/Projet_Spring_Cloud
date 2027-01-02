package com.ticketflow.bookingservice.kafka;

import org.springframework.data.jpa.repository.JpaRepository;
import java.util.List;
import java.util.UUID;

public interface BookingOutboxRepository
        extends JpaRepository<BookingOutbox, UUID> {

    boolean existsByBookingIdAndEventType(Long bookingId, String eventType);

    List<BookingOutbox>
    findTop100ByPublishedAtIsNullOrderByCreatedAtAsc();
}