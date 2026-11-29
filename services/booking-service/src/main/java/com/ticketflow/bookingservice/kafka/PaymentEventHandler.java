package com.ticketflow.bookingservice.kafka;

import com.ticketflow.bookingservice.entities.Booking;
import com.ticketflow.bookingservice.entities.BookingStatus;
import com.ticketflow.bookingservice.repos.BookingRepo;
import com.ticketflow.bookingservice.repos.SeatInventoryRepo;
import com.ticketflow.bookingservice.service.BookingExpirationService;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.Instant;
import java.util.Map;

@Service
public class PaymentEventHandler {

    private final BookingRepo bookingRepo;
    private final SeatInventoryRepo inventoryRepo;
    private final BookingOutboxService outboxService;
    private final BookingExpirationService expirationService;
    private final Clock clock;

    public PaymentEventHandler(
            BookingRepo bookingRepo,
            SeatInventoryRepo inventoryRepo,
            BookingOutboxService outboxService,
            BookingExpirationService expirationService,
            Clock clock
    ) {
        this.bookingRepo = bookingRepo;
        this.inventoryRepo = inventoryRepo;
        this.outboxService = outboxService;
        this.expirationService = expirationService;
        this.clock = clock;
    }

    @Transactional
    public void handleSuccess(KafkaEvent event) {

        Booking booking = findBooking(event);

        if (booking.getStatus() != BookingStatus.PENDING) {
            return;
        }

        if (hasExpired(booking)) {
            expirationService.expireBooking(booking.getId());
            return;
        }

        BigDecimal amount = new BigDecimal(
                event.data().get("amount").toString()
        );

        if (booking.getTotalPrice().compareTo(amount) != 0) {
            throw new IllegalArgumentException(
                    "Payment amount does not match booking"
            );
        }

        booking.confirm();
        bookingRepo.save(booking);

        saveEvent("booking.confirmed", booking, event);
    }

    @Transactional
    public void handleFailure(KafkaEvent event) {

        Booking booking = findBooking(event);

        if (booking.getStatus() != BookingStatus.PENDING) {
            return;
        }

        if (hasExpired(booking)) {
            expirationService.expireBooking(booking.getId());
            return;
        }

        booking.cancel();

        inventoryRepo.release(
                booking.getEventId(),
                booking.getQuantity()
        );

        bookingRepo.save(booking);

        saveEvent("booking.cancelled", booking, event);
    }

    private boolean hasExpired(Booking booking) {

        return booking.getExpiresAt() != null
                && !Instant.now(clock)
                .isBefore(booking.getExpiresAt());
    }

    private void saveEvent(
            String eventType,
            Booking booking,
            KafkaEvent paymentEvent
    ) {

        KafkaEvent event = KafkaEvent.create(
                eventType,
                booking.getId().toString(),
                paymentEvent.correlationId(),
                Map.of(
                        "bookingId", booking.getId(),
                        "customerId", booking.getCustomerId(),
                        "eventId", booking.getEventId(),
                        "quantity", booking.getQuantity(),
                        "totalPrice", booking.getTotalPrice(),
                        "status", booking.getStatus().name(),
                        "paymentId", paymentEvent.data().get("paymentId"),
                        "paymentStatus", paymentEvent.data().get("status")
                )
        );

        outboxService.saveEvent(booking.getId(), event);
    }

    private Booking findBooking(KafkaEvent event) {

        Long bookingId = Long.valueOf(
                event.data().get("bookingId").toString()
        );

        return bookingRepo.findByIdForUpdate(bookingId)
                .orElseThrow(() -> new IllegalStateException(
                        "Booking not found: " + bookingId
                ));
    }
}