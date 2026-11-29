package com.ticketflow.bookingservice.service;

import com.ticketflow.bookingservice.entities.Booking;
import com.ticketflow.bookingservice.repos.BookingRepo;
import com.ticketflow.bookingservice.repos.SeatInventoryRepo;
import com.ticketflow.bookingservice.kafka.BookingOutboxService;
import com.ticketflow.bookingservice.kafka.KafkaEvent;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.time.Instant;
import java.util.Map;

@Service
public class BookingExpirationService {

    private final BookingRepo bookingRepo;
    private final SeatInventoryRepo inventoryRepo;
    private final BookingOutboxService outboxService;
    private final Clock clock;

    public BookingExpirationService(
            BookingRepo bookingRepo,
            SeatInventoryRepo inventoryRepo,
            BookingOutboxService outboxService,
            Clock clock
    ) {
        this.bookingRepo = bookingRepo;
        this.inventoryRepo = inventoryRepo;
        this.outboxService = outboxService;
        this.clock = clock;
    }

    @Transactional
    public void expireBooking(Long bookingId) {

        Booking booking = bookingRepo
                .findByIdForUpdate(bookingId)
                .orElse(null);

        if (booking == null) {
            return;
        }

        if (!booking.expire(Instant.now(clock))) {
            return;
        }

        inventoryRepo.release(
                booking.getEventId(),
                booking.getQuantity()
        );

        bookingRepo.save(booking);

        KafkaEvent event = KafkaEvent.create(
                "BookingExpired",
                booking.getId().toString(),
                booking.getId().toString(),
                Map.of(
                        "bookingId", booking.getId(),
                        "customerId", booking.getCustomerId(),
                        "eventId", booking.getEventId(),
                        "quantity", booking.getQuantity(),
                        "status", booking.getStatus().name(),
                        "expiresAt", booking.getExpiresAt().toString()
                )
        );

        outboxService.saveEvent(booking.getId(), event);
    }
}