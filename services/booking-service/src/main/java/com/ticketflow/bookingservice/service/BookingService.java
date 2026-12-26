package com.ticketflow.bookingservice.service;

import com.ticketflow.bookingservice.clients.EventClient;
import com.ticketflow.bookingservice.clients.EventView;
import com.ticketflow.bookingservice.clients.EventStockClient;
import com.ticketflow.bookingservice.entities.Booking;
import com.ticketflow.bookingservice.entities.BookingStatus;
import com.ticketflow.bookingservice.exceptions.BookingRuleException;
import com.ticketflow.bookingservice.exceptions.ResourceNotFoundException;
import com.ticketflow.bookingservice.exceptions.UpstreamUnavailableException;
import com.ticketflow.bookingservice.repos.BookingRepo;
import com.ticketflow.bookingservice.kafka.BookingOutboxService;
import com.ticketflow.bookingservice.kafka.KafkaEvent;

import feign.FeignException;

import java.time.Clock;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import org.springframework.cloud.client.circuitbreaker.NoFallbackAvailableException;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionTemplate;

@Service
public class BookingService {

    private final EventClient events;
    private final EventStockClient stock;
    private final BookingRepo bookings;
    private final TransactionTemplate tx;
    private final Clock clock;
    private final BookingOutboxService outboxService;

    public BookingService(
            EventClient events,
            EventStockClient stock,
            BookingRepo bookings,
            TransactionTemplate tx,
            Clock clock,
            BookingOutboxService outboxService
    ) {
        this.events = events;
        this.stock = stock;
        this.bookings = bookings;
        this.tx = tx;
        this.clock = clock;
        this.outboxService = outboxService;
    }

    public Booking book(
            Long eventId,
            Long customerId,
            int quantity,
            String idempotencyKey
    ) {

        if (idempotencyKey == null
                || idempotencyKey.isBlank()
                || idempotencyKey.length() > 100) {

            throw new BookingRuleException(
                    "A valid Idempotency-Key is required"
            );
        }

        if (quantity < 1 || quantity > 10) {
            throw new BookingRuleException(
                    "Invalid quantity"
            );
        }

        Booking booking = bookings
                .findByCustomerIdAndIdempotencyKey(
                        customerId, idempotencyKey
                )
                .orElse(null);

        if (booking == null) {

            EventView event = fetchEvent(eventId);

            Instant now = Instant.now(clock);

            if (!"PUBLISHED".equals(event.status())) {
                throw new BookingRuleException(
                        "The event is not open for booking"
                );
            }

            if (!event.startsAt().isAfter(now)) {
                throw new BookingRuleException(
                        "The event has already started"
                );
            }

            try {

                booking = tx.execute(status -> {

                    Booking created = new Booking(
                            eventId,
                            event.title(),
                            customerId,
                            quantity,
                            event.price(),
                            now
                    );

                    created.setValidUntil(event.startsAt());

                    if (created.getExpiresAt()
                            .isAfter(event.startsAt())) {

                        created.setExpiresAt(
                                event.startsAt()
                        );
                    }

                    created.prepareReservation(
                            idempotencyKey,
                            UUID.randomUUID().toString()
                    );

                    return bookings.saveAndFlush(created);
                });

            } catch (DataIntegrityViolationException ex) {

                booking = bookings
                        .findByCustomerIdAndIdempotencyKey(
                                customerId,
                                idempotencyKey
                        )
                        .orElseThrow(() -> ex);
            }
        }

        if (!booking.getEventId().equals(eventId)
                || booking.getQuantity() != quantity) {

            throw new BookingRuleException(
                    "Idempotency key already used with different data"
            );
        }

        Long bookingId = booking.getId();

        Booking result = tx.execute(status -> {

            Booking current = findForUpdate(bookingId);

            if (current.getStatus()
                    != BookingStatus.RESERVING) {
                return current;
            }

            if (current.expire(Instant.now(clock))) {

                saveEvent("BookingExpired", current);

                return bookings.save(current);
            }

            try {

                stock.reserve(
                        current.getEventId(),
                        current.getHoldRequestId(),
                        current.getQuantity()
                );

            } catch (BookingRuleException ex) {

                current.cancel();

                return bookings.save(current);
            }

            if (current.expire(Instant.now(clock))) {

                saveEvent("BookingExpired", current);

                return bookings.save(current);
            }

            current.activate();

            Booking saved = bookings.save(current);

            saveEvent("BookingCreated", saved);

            return saved;
        });

        if (result.getStatus() == BookingStatus.CANCELLED) {
            throw new BookingRuleException(
                    "Booking cancelled or seats unavailable"
            );
        }

        if (result.getStatus() == BookingStatus.EXPIRED) {
            throw new BookingRuleException(
                    "Booking has expired"
            );
        }

        return result;
    }

    public Booking cancel(Long id) {

        return tx.execute(status -> {

            Booking booking = findForUpdate(id);

            if (booking.getStatus()
                    == BookingStatus.CANCELLED) {
                return booking;
            }

            booking.cancel();

            Booking saved = bookings.save(booking);

            saveEvent("BookingCancelled", saved);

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

        return bookings
                .findByCustomerIdOrderByCreatedAtDescIdDesc(
                        customerId
                );
    }

    /** Every booking, for an administrator. */
    public List<Booking> listAll() {

        return bookings.findAllByOrderByCreatedAtDescIdDesc();
    }

    /**
     * Bookings of the events the caller manages. Ownership stays in event-service:
     * it answers with the organizer's own events, or all of them for an administrator.
     */
    public List<Booking> listManaged(String token) {

        List<Long> eventIds;

        try {

            eventIds = events.mine("Bearer " + token)
                    .stream()
                    .map(EventView::id)
                    .toList();

        } catch (RuntimeException ex) {

            throw new UpstreamUnavailableException(
                    "event service", ex
            );
        }

        return eventIds.isEmpty()
                ? List.of()
                : bookings.findByEventIdInOrderByCreatedAtDescIdDesc(
                        eventIds
                );
    }

    private Booking findForUpdate(Long id) {

        return bookings.findByIdForUpdate(id)
                .orElseThrow(() ->
                        new ResourceNotFoundException(
                                "Booking " + id + " not found"
                        )
                );
    }

    private void saveEvent(
            String eventType,
            Booking booking
    ) {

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
                        "status", booking.getStatus().name(),
                        "expiresAt",
                        booking.getExpiresAt().toString()
                )
        );

        outboxService.saveEvent(
                booking.getId(), event
        );
    }

    private EventView fetchEvent(Long eventId) {

        try {

            return events.get(eventId);

        } catch (RuntimeException ex) {

            Throwable cause =
                    ex instanceof NoFallbackAvailableException
                            && ex.getCause() != null
                            ? ex.getCause()
                            : ex;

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