package com.ticketflow.paymentservice;

import com.ticketflow.paymentservice.clients.*;
import com.ticketflow.paymentservice.entities.Payment;
import com.ticketflow.paymentservice.kafka.*;
import com.ticketflow.paymentservice.repos.PaymentRepo;
import com.ticketflow.paymentservice.service.PaymentService;
import org.junit.jupiter.api.Test;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.web.server.ResponseStatusException;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class PaymentServiceTest {
    private final PaymentRepo repo = mock(PaymentRepo.class);
    private final BookingClient client = mock(BookingClient.class);
    private final PaymentOutboxService outbox = mock(PaymentOutboxService.class);
    private final PaymentService service = new PaymentService(repo, outbox, client,
            new TransactionTemplate(mock(PlatformTransactionManager.class)));
    private final BigDecimal price = new BigDecimal("80.00");

    private void booking(Instant expires) {
        when(client.getBooking(1L, "jwt")).thenReturn(new BookingView(1L, 2L, price, "PENDING", expires));
    }

    @Test
    void publishesSuccessWithBookingPriceAndOwner() {
        booking(Instant.now().plusSeconds(600));
        when(repo.saveAndFlush(any(Payment.class))).thenAnswer(call -> call.getArgument(0));
        service.pay(1L, price, true, "jwt");
        verify(outbox).saveEvent(eq(1L), argThat(e -> "PaymentSucceeded".equals(e.eventType())
                && price.equals(e.data().get("amount")) && Long.valueOf(2).equals(e.data().get("customerId"))));
    }

    @Test
    void declinedPaymentNeverPublishesSuccess() {
        booking(Instant.now().plusSeconds(600));
        when(repo.saveAndFlush(any(Payment.class))).thenAnswer(call -> call.getArgument(0));
        service.pay(1L, price, false, "jwt");
        verify(outbox).saveEvent(eq(1L), argThat(e -> "PaymentFailed".equals(e.eventType())));
        verifyNoMoreInteractions(outbox);
    }

    @Test
    void rejectsWrongAmountAndExpiredBooking() {
        booking(Instant.now().plusSeconds(600));
        assertEquals(400, assertThrows(ResponseStatusException.class,
                () -> service.pay(1L, BigDecimal.ONE, true, "jwt")).getStatusCode().value());
        booking(Instant.EPOCH);
        assertEquals(409, assertThrows(ResponseStatusException.class,
                () -> service.pay(1L, price, true, "jwt")).getStatusCode().value());
        verifyNoInteractions(outbox);
    }

    @Test
    void concurrentUniqueConstraintConflictReturnsWinnerWithoutPublishingAgain() {
        booking(Instant.now().plusSeconds(600));
        Payment winner = new Payment(1L, price);
        winner.succeed();
        when(repo.findByBookingId(1L)).thenReturn(Optional.empty()).thenReturn(Optional.empty())
                .thenReturn(Optional.of(winner));
        when(repo.saveAndFlush(any(Payment.class))).thenThrow(new DataIntegrityViolationException("duplicate"));
        assertSame(winner, service.pay(1L, price, true, "jwt"));
        verifyNoInteractions(outbox);
    }
}
