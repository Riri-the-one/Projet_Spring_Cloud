package com.ticketflow.bookingservice;

import com.ticketflow.bookingservice.entities.Booking;
import com.ticketflow.bookingservice.entities.BookingStatus;
import com.ticketflow.bookingservice.kafka.*;
import com.ticketflow.bookingservice.repos.BookingRepo;
import com.ticketflow.bookingservice.service.BookingExpirationService;
import org.junit.jupiter.api.Test;
import org.springframework.test.util.ReflectionTestUtils;

import java.math.BigDecimal;
import java.time.*;
import java.util.*;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class PaymentEventHandlerTest {
    private final Instant now = Instant.parse("2026-01-01T12:00:00Z");
    private final BookingRepo repo = mock(BookingRepo.class);
    private final BookingOutboxService outbox = mock(BookingOutboxService.class);
    private final BookingExpirationService expiration = mock(BookingExpirationService.class);
    private final PaymentEventHandler handler = new PaymentEventHandler(repo, outbox, expiration,
            Clock.fixed(now, ZoneOffset.UTC));
    private final Booking booking = new Booking(3L, "Concert", 2L, 2, BigDecimal.TEN, now);

    PaymentEventHandlerTest() {
        ReflectionTestUtils.setField(booking, "id", 1L);
        booking.setValidUntil(now.plusSeconds(7200));
        when(repo.findByIdForUpdate(1L)).thenReturn(Optional.of(booking));
    }

    private KafkaEvent payment(long customer) {
        return new KafkaEvent(UUID.randomUUID(), "PaymentSucceeded", 1, "payment-service",
                now, "1", 1L, "order-1", Map.of("bookingId", 1, "customerId", customer,
                "amount", 20, "paymentId", 4, "status", "SUCCEEDED"));
    }

    @Test
    void duplicateDeliveryProducesOneConfirmation() {
        KafkaEvent event = payment(2);
        handler.handleSuccess(event);
        handler.handleSuccess(event);
        assertEquals(BookingStatus.CONFIRMED, booking.getStatus());
        verify(outbox).saveEvent(eq(1L), argThat(e -> "BookingConfirmed".equals(e.eventType())
                && e.schemaVersion() == 1 && "order-1".equals(e.correlationId())));
        verifyNoMoreInteractions(outbox);
    }

    @Test
    void expiresAtDeadlineWithoutIssuingTicket() {
        booking.setExpiresAt(now);
        handler.handleSuccess(payment(2));
        verify(expiration).expireBooking(1L);
        verifyNoInteractions(outbox);
    }

    @Test
    void refusesPaymentFromAnotherCustomer() {
        assertThrows(IllegalArgumentException.class, () -> handler.handleSuccess(payment(99)));
        assertEquals(BookingStatus.PENDING, booking.getStatus());
        verifyNoInteractions(outbox);
    }
}
