package com.ticketflow.notificationservice;

import static com.ticketflow.notificationservice.kafka.BusinessNotificationListenerTest.event;
import static org.assertj.core.api.Assertions.*;

import com.ticketflow.notificationservice.domain.NotificationCommand.Kind;
import com.ticketflow.notificationservice.repo.NotificationRepo;
import com.ticketflow.notificationservice.repo.QuarantineRepo;
import com.ticketflow.notificationservice.repo.ReceiptRepo;
import com.ticketflow.notificationservice.service.DeliveryWorker;
import java.time.Duration;
import java.util.UUID;
import java.util.concurrent.TimeUnit;
import java.util.function.BooleanSupplier;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.kafka.config.KafkaListenerEndpointRegistry;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.test.context.*;

@EnabledIfEnvironmentVariable(named = "BUSINESS_KAFKA_TEST_BOOTSTRAP", matches = "127[.]0[.]0[.]1:39092")
@SpringBootTest(properties = {
        "ticketflow.notification.ingress=business",
        "ticketflow.notification.business-enabled=true",
        "ticketflow.notification.failure-authority=payment"
})
@ActiveProfiles("postgresql")
class NotificationBusinessKafkaIT {
    private static final String BOOKING = "ticketflow.booking.events.v1";
    private static final String PAYMENT = "ticketflow.payment.events.v1";
    @Autowired KafkaTemplate<String, String> kafka;
    @Autowired KafkaListenerEndpointRegistry listeners;
    @Autowired NotificationRepo inbox;
    @Autowired QuarantineRepo quarantine;
    @Autowired ReceiptRepo receipts;
    @Autowired DeliveryWorker worker;

    @DynamicPropertySource
    static void properties(DynamicPropertyRegistry properties) {
        NotificationPostgresqlProperties.register(properties);
        properties.add("spring.kafka.bootstrap-servers", () -> System.getenv("BUSINESS_KAFKA_TEST_BOOTSTRAP"));
    }

    @Test void oneFailureAuthorityAndDurableInboxSurviveConsumerRestart() throws Exception {
        var authoritative = UUID.randomUUID();
        var alternate = UUID.randomUUID();
        var code = "\"failureCode\":\"TEST_DECLINED\"";
        var payment = event(PAYMENT, authoritative, "PaymentFailed", "payment-service", code);
        var booking = event(BOOKING, alternate, "BookingPaymentFailed", "booking-service", code);
        listeners.stop();
        try {
            kafka.send(PAYMENT, payment.key(), payment.value()).get(15, TimeUnit.SECONDS);
            assertThat(inbox.existsById(authoritative)).isFalse();
        } finally {
            listeners.start();
        }
        var rejected = kafka.send(BOOKING, booking.key(), booking.value()).get(15, TimeUnit.SECONDS).getRecordMetadata();
        await(() -> quarantine.existsByTopicAndPartitionAndOffset(BOOKING, rejected.partition(), rejected.offset()));
        await(() -> inbox.existsById(authoritative));
        worker.deliver(authoritative);
        worker.deliver(authoritative);
        worker.deliver(authoritative);
        kafka.send(PAYMENT, payment.key(), payment.value()).get(15, TimeUnit.SECONDS);
        var marker = kafka.send(PAYMENT, payment.key(), payment.value().replace("456", "457"))
                .get(15, TimeUnit.SECONDS).getRecordMetadata();
        await(() -> quarantine.existsByTopicAndPartitionAndOffset(PAYMENT, marker.partition(), marker.offset()));
        assertThat(inbox.existsById(alternate)).isFalse();
        var notification = inbox.findById(authoritative).orElseThrow();
        assertThat(notification.getKind()).isEqualTo(Kind.FAILURE);
        assertThat(notification.getAttempts()).isEqualTo(3);
        assertThat(receipts.findById(authoritative)).isPresent();
    }

    private static void await(BooleanSupplier condition) throws InterruptedException {
        long deadline = System.nanoTime() + Duration.ofSeconds(30).toNanos();
        while (!condition.getAsBoolean() && System.nanoTime() < deadline) Thread.sleep(100);
        assertThat(condition.getAsBoolean()).isTrue();
    }
}
