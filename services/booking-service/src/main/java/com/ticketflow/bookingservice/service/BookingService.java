package com.ticketflow.bookingservice.service;

import com.ticketflow.bookingservice.clients.EventClient;
import com.ticketflow.bookingservice.clients.EventView;
import com.ticketflow.bookingservice.entities.Booking;
import com.ticketflow.bookingservice.exceptions.BookingRuleException;
import com.ticketflow.bookingservice.exceptions.ResourceNotFoundException;
import com.ticketflow.bookingservice.exceptions.UpstreamUnavailableException;
import com.ticketflow.bookingservice.repos.BookingRepo;
import com.ticketflow.bookingservice.repos.SeatInventoryRepo;
import com.ticketflow.bookingservice.kafka.BookingOutboxService;
import com.ticketflow.bookingservice.kafka.KafkaEvent;

import feign.FeignException;
import java.time.Clock;
import java.time.Instant;
import java.util.List;
import java.util.Map;

import org.springframework.cloud.client.circuitbreaker.NoFallbackAvailableException;
import org.springframework.dao.DataAccessException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionTemplate;

@Service
public class BookingService {

    private final EventClient events;
    private final BookingRepo bookings;
    private final SeatInventoryRepo inventory;
    private final SeatInventoryInitializer initializer;
    private final TransactionTemplate tx;
    private final Clock clock;
    private final BookingOutboxService outboxService;

    public BookingService(
            EventClient events,
            BookingRepo bookings,
            SeatInventoryRepo inventory,
            SeatInventoryInitializer initializer,
            TransactionTemplate tx,
            Clock clock,
            BookingOutboxService outboxService
    ) {
        this.events = events;
        this.bookings = bookings;
        this.inventory = inventory;
        this.initializer = initializer;
        this.tx = tx;
        this.clock = clock;
        this.outboxService = outboxService;
    }

    public Booking book(Long eventId, Long customerId, int quantity) {

        EventView event = fetchEvent(eventId);

        if (!"PUBLISHED".equals(event.status())) {
            throw new BookingRuleException(
                    "The event is not open for booking"
            );
        }

        if (!event.startsAt().isAfter(Instant.now(clock))) {
            throw new BookingRuleException(
                    "The event has already started"
            );
        }

        try {
            initializer.ensureExists(eventId, event.capacity());
        } catch (DataAccessException concurrentCreation) {
        }

        return tx.execute(status -> {

            if (inventory.reserve(
                    eventId, quantity, event.capacity()) == 0) {

                throw new BookingRuleException(
                        "Not enough seats left for this event"
                );
            }

            Booking booking = new Booking(
                    eventId,
                    event.title(),
                    customerId,
                    quantity,
                    event.price(),
                    Instant.now(clock)
            );

            booking.setValidUntil(event.startsAt());

            Booking saved = bookings.save(booking);

            saveEvent("booking.created", saved);

            return saved;
        });
    }

    public Booking cancel(Long id) {

        return tx.execute(status -> {

            Booking booking = bookings.findByIdForUpdate(id)
                    .orElseThrow(() ->
                            new ResourceNotFoundException(
                                    "Booking " + id + " not found"
                            )
                    );

            booking.cancel();

            inventory.release(
                    booking.getEventId(),
                    booking.getQuantity()
            );

            Booking saved = bookings.save(booking);

            saveEvent("booking.cancelled", saved);

            return saved;
        });
    }

    public Booking get(Long id) {

        return bookings.findById(id)
                .orElseThrow(() ->
                        new ResourceNotFoundException(
                                "Booking " + id + " not found"
                        )
                );
    }

    public List<Booking> list(Long customerId) {

        return customerId == null
                ? bookings.findAllByOrderByCreatedAtDescIdDesc()
                : bookings.findByCustomerIdOrderByCreatedAtDescIdDesc(
                customerId
        );
    }

    private void saveEvent(String eventType, Booking booking) {

        KafkaEvent event = KafkaEvent.create(
                eventType,
                booking.getId().toString(),
                booking.getId().toString(),
                Map.of(
                        "bookingId", booking.getId(),
                        "eventId", booking.getEventId(),
                        "customerId", booking.getCustomerId(),
                        "quantity", booking.getQuantity(),
                        "totalPrice", booking.getTotalPrice(),
                        "status", booking.getStatus().name()
                )
        );

        outboxService.saveEvent(booking.getId(), event);
    }

    private EventView fetchEvent(Long eventId) {

        try {
            return events.get(eventId);

        } catch (RuntimeException e) {

            Throwable cause =
                    (e instanceof NoFallbackAvailableException
                            && e.getCause() != null)
                            ? e.getCause()
                            : e;

            if (cause instanceof FeignException feign
                    && feign.status() == 404) {

                throw new ResourceNotFoundException(
                        "Event " + eventId + " not found"
                );
            }

            throw new UpstreamUnavailableException(
                    "event service", cause
            );
        }
    }
}