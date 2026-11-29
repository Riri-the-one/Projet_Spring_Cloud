package com.ticketflow.paymentservice.service;

import com.ticketflow.paymentservice.clients.BookingClient;
import com.ticketflow.paymentservice.clients.BookingView;
import com.ticketflow.paymentservice.entities.Payment;
import com.ticketflow.paymentservice.repos.PaymentRepo;
import com.ticketflow.paymentservice.kafka.KafkaEvent;
import com.ticketflow.paymentservice.kafka.PaymentOutboxService;

import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.http.HttpStatus;
import org.springframework.web.server.ResponseStatusException;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.HashMap;
import java.util.Map;

@Service
public class PaymentService {

    private final PaymentRepo paymentRepo;
    private final PaymentOutboxService outboxService;
    private final BookingClient bookingClient;
    private final TransactionTemplate tx;

    public PaymentService(
            PaymentRepo paymentRepo,
            PaymentOutboxService outboxService,
            BookingClient bookingClient,
            TransactionTemplate tx
    ) {
        this.paymentRepo = paymentRepo;
        this.outboxService = outboxService;
        this.bookingClient = bookingClient;
        this.tx = tx;
    }

    public Payment pay(
            Long bookingId,
            BigDecimal amount,
            boolean success,
            String token
    ) {

        if (bookingId == null || bookingId <= 0) {
            throw new ResponseStatusException(
                    HttpStatus.BAD_REQUEST,
                    "Invalid booking ID"
            );
        }

        if (amount == null || amount.signum() <= 0) {
            throw new ResponseStatusException(
                    HttpStatus.BAD_REQUEST,
                    "Invalid payment amount"
            );
        }

        BookingView booking =
                bookingClient.getBooking(bookingId, token);

        if (booking == null) {
            throw new ResponseStatusException(
                    HttpStatus.NOT_FOUND,
                    "Booking not found"
            );
        }

        if (booking.totalPrice().compareTo(amount) != 0) {
            throw new ResponseStatusException(
                    HttpStatus.BAD_REQUEST,
                    "Invalid payment amount"
            );
        }

        Payment existing = paymentRepo
                .findByBookingId(bookingId)
                .orElse(null);

        if (existing != null) {
            return existing;
        }

        if (!"PENDING".equals(booking.status())) {
            throw new ResponseStatusException(
                    HttpStatus.CONFLICT,
                    "Booking is not pending"
            );
        }

        if (booking.expiresAt() == null
                || !Instant.now().isBefore(
                booking.expiresAt())) {

            throw new ResponseStatusException(
                    HttpStatus.CONFLICT,
                    "Booking has expired"
            );
        }

        try {

            return tx.execute(transaction -> {

                Payment previous = paymentRepo
                        .findByBookingId(bookingId)
                        .orElse(null);

                if (previous != null) {
                    return previous;
                }

                if (!Instant.now().isBefore(
                        booking.expiresAt())) {

                    throw new ResponseStatusException(
                            HttpStatus.CONFLICT,
                            "Booking has expired"
                    );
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

                Payment savedPayment =
                        paymentRepo.saveAndFlush(payment);

                String eventType = success
                        ? "PaymentSucceeded"
                        : "PaymentFailed";

                Map<String, Object> data = new HashMap<>();

                data.put(
                        "paymentId",
                        savedPayment.getId()
                );

                data.put("bookingId", bookingId);

                data.put(
                        "customerId",
                        booking.customerId()
                );

                data.put(
                        "amount",
                        booking.totalPrice()
                );

                data.put(
                        "status",
                        savedPayment.getStatus().name()
                );

                if (!success) {
                    data.put(
                            "failureCode",
                            "PAYMENT_DECLINED"
                    );
                }

                KafkaEvent event = KafkaEvent.create(
                        eventType,
                        bookingId.toString(),
                        bookingId.toString(),
                        data
                );

                outboxService.saveEvent(
                        bookingId,
                        event
                );

                return savedPayment;
            });

        } catch (DataIntegrityViolationException ex) {

            return paymentRepo
                    .findByBookingId(bookingId)
                    .orElseThrow(() -> ex);
        }
    }
}