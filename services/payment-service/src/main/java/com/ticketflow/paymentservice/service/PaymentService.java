package com.ticketflow.paymentservice.service;

import com.ticketflow.paymentservice.clients.BookingClient;
import com.ticketflow.paymentservice.clients.BookingView;
import com.ticketflow.paymentservice.entities.Payment;
import com.ticketflow.paymentservice.repos.PaymentRepo;
import com.ticketflow.paymentservice.kafka.KafkaEvent;
import com.ticketflow.paymentservice.kafka.PaymentOutboxService;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.Map;

@Service
public class PaymentService {

    private final PaymentRepo paymentRepo;
    private final PaymentOutboxService outboxService;
    private final BookingClient bookingClient;

    public PaymentService(
            PaymentRepo paymentRepo,
            PaymentOutboxService outboxService,
            BookingClient bookingClient
    ) {
        this.paymentRepo = paymentRepo;
        this.outboxService = outboxService;
        this.bookingClient = bookingClient;
    }

    @Transactional
    public Payment pay(
            Long bookingId,
            BigDecimal amount,
            boolean success
    ) {

        if (bookingId == null || bookingId <= 0) {
            throw new IllegalArgumentException("Invalid booking ID");
        }

        if (amount == null || amount.signum() <= 0) {
            throw new IllegalArgumentException("Invalid amount");
        }

        BookingView booking = bookingClient.getBooking(bookingId);

        if (booking == null) {
            throw new IllegalArgumentException("Booking not found");
        }

        if (booking.totalPrice().compareTo(amount) != 0) {
            throw new IllegalArgumentException("Invalid payment amount");
        }

        Payment existing = paymentRepo.findByBookingId(bookingId)
                .orElse(null);

        if (existing != null) {
            return existing;
        }

        if (!"PENDING".equals(booking.status())) {
            throw new IllegalStateException("Booking is not pending");
        }

        if (booking.expiresAt() == null
                || !Instant.now().isBefore(booking.expiresAt())) {
            throw new IllegalStateException("Booking has expired");
        }

        Payment payment = new Payment(
                bookingId,
                booking.totalPrice()
        );

        if (success) {
            payment.succeed();
        } else {
            payment.fail();
        }

        Payment savedPayment = paymentRepo.save(payment);

        String eventType = success
                ? "payment.succeeded"
                : "payment.failed";

        KafkaEvent event = KafkaEvent.create(
                eventType,
                savedPayment.getId().toString(),
                bookingId.toString(),
                Map.of(
                        "paymentId", savedPayment.getId(),
                        "bookingId", bookingId,
                        "amount", booking.totalPrice(),
                        "status", savedPayment.getStatus().name()
                )
        );

        outboxService.saveEvent(bookingId, event);

        return savedPayment;
    }
}