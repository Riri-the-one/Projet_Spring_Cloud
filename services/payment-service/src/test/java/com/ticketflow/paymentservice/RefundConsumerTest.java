package com.ticketflow.paymentservice;

import com.ticketflow.paymentservice.entities.Payment;
import com.ticketflow.paymentservice.entities.PaymentStatus;
import com.ticketflow.paymentservice.kafka.RefundConsumer;
import com.ticketflow.paymentservice.repos.PaymentRepo;
import org.apache.kafka.clients.consumer.ConsumerRecord;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.json.JsonMapper;
import java.math.BigDecimal;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class RefundConsumerTest {
    private final PaymentRepo repo = mock(PaymentRepo.class);
    private final RefundConsumer consumer = new RefundConsumer(repo, new JsonMapper());
    private final Payment payment = new Payment(1L, BigDecimal.TEN);

    private ConsumerRecord<String, String> request(int amount) {
        when(repo.findByIdAndBookingId(4L, 1L)).thenReturn(Optional.of(payment));
        return new ConsumerRecord<>("ticketflow.payment.refunds.v1", 0, 0L, "1", """
                {"eventType":"PaymentRefundRequested","source":"booking-service","schemaVersion":1,
                 "aggregateId":"1","aggregateVersion":3,"data":{"bookingId":1,"paymentId":4,
                 "status":"EXPIRED","amount":%d}}
                """.formatted(amount));
    }

    @Test
    void repeatedRefundIsIdempotent() {
        payment.succeed();
        var record = request(10);
        consumer.consume(record);
        consumer.consume(record);
        assertEquals(PaymentStatus.REFUNDED, payment.getStatus());
    }

    @Test
    void wrongAmountOrDeclinedPaymentCannotBeRefunded() {
        payment.succeed();
        assertThrows(IllegalArgumentException.class, () -> consumer.consume(request(11)));
        assertEquals(PaymentStatus.SUCCEEDED, payment.getStatus());
        payment.fail();
        assertThrows(IllegalStateException.class, () -> consumer.consume(request(10)));
        assertEquals(PaymentStatus.FAILED, payment.getStatus());
    }
}
