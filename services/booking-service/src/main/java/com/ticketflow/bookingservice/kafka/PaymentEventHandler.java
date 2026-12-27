package com.ticketflow.bookingservice.kafka;

import com.ticketflow.bookingservice.entities.Booking;
import com.ticketflow.bookingservice.entities.BookingStatus;
import com.ticketflow.bookingservice.repos.BookingRepo;
import com.ticketflow.bookingservice.service.BookingExpirationService;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.Instant;
import java.util.List;
import java.util.Map;

@Service
public class PaymentEventHandler {

    private final BookingRepo bookingRepo;
    private final BookingOutboxService outboxService;
    private final BookingExpirationService expirationService;
    private final Clock clock;

    public PaymentEventHandler(
            BookingRepo bookingRepo,
            BookingOutboxService outboxService,
            BookingExpirationService expirationService,
            Clock clock
    ) {

        this.bookingRepo = bookingRepo;
        this.outboxService = outboxService;
        this.expirationService = expirationService;
        this.clock = clock;
    }

    @Transactional
    public void handleSuccess(KafkaEvent event) {

        Booking booking = findBooking(event);

        boolean expired = booking.getStatus() == BookingStatus.EXPIRED;
        if (!expired && booking.getStatus() != BookingStatus.PENDING) return;
        validatePayment(booking, event);

        if (expired || hasExpired(booking)) {
            if (!expired) {
                if (booking.getExpiresAt() == null) throw new IllegalStateException("Missing deadline");
                expirationService.expireBooking(booking.getId());
            }
            outboxService.saveEvent(booking.getId(), KafkaEvent.create(
                    "PaymentRefundRequested", booking.getId().toString(), event.correlationId(),
                    Map.of("bookingId", booking.getId(), "status", "EXPIRED",
                            "paymentId", Long.valueOf(event.data().get("paymentId").toString()),
                            "amount", booking.getTotalPrice())));
            return;
        }

        if (booking.getValidUntil() == null
                || !booking.getValidUntil().isAfter(
                Instant.now(clock))) {

            throw new IllegalStateException(
                    "Invalid ticket validity"
            );
        }

        if (!booking.confirm()) {
            return;
        }

        bookingRepo.save(booking);

        Map<String, Object> line = Map.of(
                "lineId", "line-" + booking.getId(),
                "eventId", booking.getEventId(),
                "quantity", booking.getQuantity(),
                "validUntil",
                booking.getValidUntil().toString()
        );

        KafkaEvent confirmed = KafkaEvent.create(
                "BookingConfirmed",
                booking.getId().toString(),
                event.correlationId(),
                Map.of(
                        "bookingId", booking.getId(),
                        "customerId", booking.getCustomerId(),
                        "status", "CONFIRMED",
                        "paymentStatus", "SUCCEEDED",
                        "paymentId",
                        event.data().get("paymentId").toString(),
                        "lines", List.of(line)
                )
        );

        outboxService.saveEvent(
                booking.getId(),
                confirmed
        );
    }

    @Transactional
    public void handleFailure(KafkaEvent event) {

        Booking booking = findBooking(event);

        if (booking.getStatus() != BookingStatus.PENDING) {
            return;
        }

        validatePayment(booking, event);

        if (hasExpired(booking)) {

            expirationService.expireBooking(
                    booking.getId()
            );

            return;
        }

        booking.cancel();

        bookingRepo.save(booking);

        KafkaEvent cancelled = KafkaEvent.create(
                "BookingCancelled",
                booking.getId().toString(),
                event.correlationId(),
                Map.of(
                        "bookingId", booking.getId(),
                        "customerId", booking.getCustomerId(),
                        "status", "CANCELLED",
                        "paymentStatus", "FAILED",
                        "paymentId",
                        event.data().get("paymentId").toString()
                )
        );

        outboxService.saveEvent(
                booking.getId(),
                cancelled
        );
    }

    private void validatePayment(
            Booking booking,
            KafkaEvent event
    ) {

        if (event.data().get("paymentId") == null
                || event.data().get("amount") == null
                || event.data().get("customerId") == null) {

            throw new IllegalArgumentException(
                    "Missing payment data"
            );
        }

        BigDecimal amount = new BigDecimal(
                event.data().get("amount").toString()
        );

        if (booking.getTotalPrice().compareTo(amount) != 0) {

            throw new IllegalArgumentException(
                    "Payment amount does not match booking"
            );
        }

        if (!booking.getCustomerId().toString().equals(
                event.data().get("customerId").toString())) {

            throw new IllegalArgumentException(
                    "Payment customer does not match booking"
            );
        }
    }

    private boolean hasExpired(Booking booking) {

        return booking.getExpiresAt() == null
                || !Instant.now(clock).isBefore(
                booking.getExpiresAt()
        );
    }

    private Booking findBooking(KafkaEvent event) {

        Long bookingId = Long.valueOf(
                event.data().get("bookingId").toString()
        );

        return bookingRepo.findByIdForUpdate(bookingId)
                .orElseThrow(() ->
                        new IllegalStateException(
                                "Booking not found: " + bookingId
                        )
                );
    }
}