package com.ticketflow.notificationservice.kafka;

import static com.ticketflow.notificationservice.kafka.BusinessEnvelope.*;

import com.ticketflow.notificationservice.domain.NotificationCommand;
import com.ticketflow.notificationservice.domain.NotificationCommand.Kind;
import com.ticketflow.notificationservice.service.NotificationInbox;
import java.time.Clock;
import org.apache.kafka.clients.consumer.ConsumerRecord;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.kafka.annotation.KafkaListener;
import org.springframework.stereotype.Component;

@Component
@ConditionalOnProperty(name = "ticketflow.notification.ingress", havingValue = "business")
class BusinessNotificationListener {
    private static final String BOOKING = "ticketflow.booking.events.v1";
    private static final String PAYMENT = "ticketflow.payment.events.v1";

    private final NotificationInbox inbox;
    private final KafkaQuarantine quarantine;
    private final Clock clock;
    private final String failureAuthority;

    BusinessNotificationListener(NotificationInbox inbox, KafkaQuarantine quarantine, Clock clock,
            @Value("${ticketflow.notification.failure-authority:off}") String failureAuthority) {
        this.inbox = inbox;
        this.quarantine = quarantine;
        this.clock = clock;
        this.failureAuthority = failureAuthority;
    }

    @KafkaListener(topics = {BOOKING, PAYMENT}, groupId = "ticketflow-notification-business-v1")
    public void receive(ConsumerRecord<String, String> record) {
        try {
            var event = read(record.key(), record.value());
            var expectedSource = PAYMENT.equals(record.topic()) ? "payment-service" : "booking-service";
            if (!expectedSource.equals(event.source()) || event.time().isAfter(clock.instant().plusSeconds(30))) {
                throw invalid();
            }
            var kind = kind(record.topic(), event);
            if (kind == null) {
                quarantine.record(record, "UNSUPPORTED_OR_NON_AUTHORITATIVE");
                return;
            }
            var customerId = positive(event.data(), "customerId");
            if (kind == Kind.CANCELLATION && "payment".equals(failureAuthority)
                    && "FAILED".equals(event.data().path("paymentStatus").asString(""))) {
                // PaymentFailed is the customer notification for this same decline.
                string(event.data(), "paymentId", 128);
                return;
            }
            inbox.accept(new NotificationCommand(event.id(), event.bookingId(), customerId,
                    kind, event.time()));
        } catch (IllegalArgumentException invalid) {
            quarantine.record(record, "INVALID_BUSINESS_EVENT");
        } catch (NotificationInbox.Conflict conflict) {
            quarantine.record(record, "EVENT_ID_CONFLICT");
        }
    }

    private Kind kind(String topic, BusinessEnvelope event) {
        var data = event.data();
        return switch (event.type()) {
            case "BookingConfirmed" -> {
                if (!BOOKING.equals(topic) || !"CONFIRMED".equals(string(data, "status", 20))
                        || !"SUCCEEDED".equals(string(data, "paymentStatus", 20))) throw invalid();
                string(data, "paymentId", 128);
                yield Kind.CONFIRMATION;
            }
            case "BookingCancelled" -> {
                if (!BOOKING.equals(topic) || !"CANCELLED".equals(string(data, "status", 20))) throw invalid();
                yield Kind.CANCELLATION;
            }
            case "BookingPaymentFailed" -> failure(BOOKING, topic, "booking", event);
            case "PaymentFailed" -> failure(PAYMENT, topic, "payment", event);
            default -> null;
        };
    }

    private Kind failure(String expectedTopic, String topic, String authority, BusinessEnvelope event) {
        if (!expectedTopic.equals(topic)) throw invalid();
        if (!authority.equals(failureAuthority)) return null;
        string(event.data(), "failureCode", 64);
        return Kind.FAILURE;
    }
}
