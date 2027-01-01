package com.ticketflow.notificationservice.kafka;

import static org.assertj.core.api.Assertions.*;
import static org.mockito.Mockito.*;

import com.ticketflow.notificationservice.domain.NotificationCommand.Kind;
import com.ticketflow.notificationservice.repo.NotificationRepo;
import com.ticketflow.notificationservice.service.NotificationInbox;
import java.time.Clock;
import java.util.UUID;
import org.apache.kafka.clients.consumer.ConsumerRecord;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.ApplicationContext;
import org.springframework.test.context.ActiveProfiles;

@SpringBootTest
@ActiveProfiles("demo-h2")
public class BusinessNotificationListenerTest {
    static final String BOOKING = "ticketflow.booking.events.v1";
    static final String PAYMENT = "ticketflow.payment.events.v1";
    @Autowired NotificationInbox inbox;
    @Autowired NotificationRepo notifications;
    @Autowired ApplicationContext context;
    KafkaQuarantine quarantine = mock(KafkaQuarantine.class);

    public static ConsumerRecord<String, String> event(String topic, UUID id, String type, String source, String data) {
        return new ConsumerRecord<>(topic, 0, 1, "123", """
                {"eventId":"%s","eventType":"%s","schemaVersion":1,"source":"%s","aggregateId":"123",
                 "aggregateVersion":2,"correlationId":"test-notification","occurredAt":"2020-01-01T00:00:00Z",
                 "data":{"bookingId":123,"customerId":456,%s}}
                """.formatted(id, type, source, data));
    }

    private BusinessNotificationListener listener(String authority) {
        return new BusinessNotificationListener(inbox, quarantine, Clock.systemUTC(), authority);
    }

    @Test void defaultRuntimeHasNoBusinessListener() {
        assertThat(context.getBeansOfType(BusinessNotificationListener.class)).isEmpty();
    }

    @ParameterizedTest
    @CsvSource({"BookingConfirmed,CONFIRMED,CONFIRMATION", "BookingCancelled,CANCELLED,CANCELLATION"})
    void persistsInExistingInboxAndDetectsConflictingReplay(String type, String status, Kind expected) {
        var id = UUID.randomUUID();
        var record = event(BOOKING, id, type, "booking-service",
                "\"status\":\"%s\",\"paymentStatus\":\"SUCCEEDED\",\"paymentId\":\"test-only\"".formatted(status));
        listener("off").receive(record);
        listener("off").receive(record);
        assertThat(notifications.findById(id).orElseThrow().getKind()).isEqualTo(expected);
        var conflict = new ConsumerRecord<>(BOOKING, 0, 2, record.key(), record.value().replace("456", "457"));
        listener("off").receive(conflict);
        verify(quarantine).record(conflict, "EVENT_ID_CONFLICT");
    }

    @ParameterizedTest
    @CsvSource({"off,false,false", "booking,true,false", "payment,false,true"})
    void oneSourceOrNeitherCanGenerateAFailure(String authority, boolean fromBooking, boolean fromPayment) {
        var bookingId = UUID.randomUUID();
        var paymentId = UUID.randomUUID();
        var booking = event(BOOKING, bookingId, "BookingPaymentFailed", "booking-service", "\"failureCode\":\"TEST_DECLINED\"");
        var payment = event(PAYMENT, paymentId, "PaymentFailed", "payment-service", "\"failureCode\":\"TEST_DECLINED\"");
        listener(authority).receive(booking);
        listener(authority).receive(payment);
        assertThat(notifications.existsById(bookingId)).isEqualTo(fromBooking);
        assertThat(notifications.existsById(paymentId)).isEqualTo(fromPayment);
    }

    @ParameterizedTest
    @CsvSource({"off,true,false", "payment,false,true"})
    void declinedPaymentAndItsBookingCancellationProduceOneNotification(
            String authority, boolean expectCancellation, boolean expectFailure) {
        var paymentId = UUID.randomUUID();
        var cancellationId = UUID.randomUUID();
        var payment = event(PAYMENT, paymentId, "PaymentFailed", "payment-service",
                "\"status\":\"FAILED\",\"paymentId\":41,\"failureCode\":\"PAYMENT_DECLINED\"");
        var cancellation = event(BOOKING, cancellationId, "BookingCancelled", "booking-service",
                "\"status\":\"CANCELLED\",\"paymentStatus\":\"FAILED\",\"paymentId\":\"41\"");
        var consumer = listener(authority);
        consumer.receive(cancellation);
        consumer.receive(payment);
        consumer.receive(payment);
        consumer.receive(cancellation);
        assertThat(notifications.existsById(paymentId)).isEqualTo(expectFailure);
        assertThat(notifications.existsById(cancellationId)).isEqualTo(expectCancellation);
    }

    /** A cancellation asked by the customer has no paymentStatus: it must notify, not block the partition. */
    @Test void customerCancellationIsNotifiedWhenPaymentOwnsTheFailures() {
        var id = UUID.randomUUID();
        listener("payment").receive(event(BOOKING, id, "BookingCancelled", "booking-service", "\"status\":\"CANCELLED\""));
        assertThat(notifications.findById(id).orElseThrow().getKind()).isEqualTo(Kind.CANCELLATION);
    }

    @Test void lateConfirmationDoesNotRewriteTheCancellationFact() {
        var cancelled = UUID.randomUUID();
        var confirmed = UUID.randomUUID();
        var cancellation = event(BOOKING, cancelled, "BookingCancelled", "booking-service", "\"status\":\"CANCELLED\"");
        var earlier = event(BOOKING, confirmed, "BookingConfirmed", "booking-service",
                "\"status\":\"CONFIRMED\",\"paymentStatus\":\"SUCCEEDED\",\"paymentId\":\"test-only\"");
        var confirmation = new ConsumerRecord<>(BOOKING, 0, 2, earlier.key(), earlier.value()
                .replace("2020-01-01", "2019-12-31").replace("\"aggregateVersion\":2", "\"aggregateVersion\":1"));
        listener("off").receive(cancellation);
        listener("off").receive(confirmation);
        assertThat(notifications.findById(cancelled).orElseThrow().getKind()).isEqualTo(Kind.CANCELLATION);
        assertThat(notifications.findById(confirmed).orElseThrow().getKind()).isEqualTo(Kind.CONFIRMATION);
    }

    @Test void quarantineInvalidKeyAndUnsupportedType() {
        var id = UUID.randomUUID();
        var record = event(BOOKING, id, "BookingExpired", "booking-service", "\"status\":\"EXPIRED\"");
        var wrongKey = new ConsumerRecord<>(BOOKING, 0, 2, "124", record.value());
        listener("off").receive(record);
        listener("off").receive(wrongKey);
        verify(quarantine).record(record, "UNSUPPORTED_OR_NON_AUTHORITATIVE");
        verify(quarantine).record(wrongKey, "INVALID_BUSINESS_EVENT");
        assertThat(notifications.existsById(id)).isFalse();
    }
}
