package com.ticketflow.ticketservice;

import static com.ticketflow.ticketservice.kafka.TicketBusinessListenerTest.confirmation;
import static org.assertj.core.api.Assertions.*;

import com.ticketflow.ticketservice.repo.TicketBatchRepo;
import com.ticketflow.ticketservice.repo.TicketRepo;
import java.time.Duration;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.TimeUnit;
import java.util.function.BooleanSupplier;
import org.apache.kafka.clients.admin.Admin;
import org.apache.kafka.common.TopicPartition;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.kafka.config.KafkaListenerEndpointRegistry;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.test.context.*;

@EnabledIfEnvironmentVariable(named = "BUSINESS_KAFKA_TEST_BOOTSTRAP", matches = "127[.]0[.]0[.]1:39092")
@SpringBootTest(properties = {
        "ticketflow.ticket.business-enabled=true",
        "spring.kafka.consumer.enable-auto-commit=false",
        "spring.kafka.consumer.auto-offset-reset=earliest",
        "spring.kafka.listener.ack-mode=record",
        "spring.kafka.listener.missing-topics-fatal=true"
})
@ActiveProfiles("postgresql")
class TicketBusinessKafkaIT extends TicketJwtSupport {
    private static final String TOPIC = "ticketflow.booking.events.v1";
    private static final String GROUP = "ticketflow-ticket-business-v1";
    @Autowired KafkaTemplate<String, String> kafka;
    @Autowired KafkaListenerEndpointRegistry listeners;
    @Autowired TicketBatchRepo batches;
    @Autowired TicketRepo tickets;
    @Autowired JdbcTemplate jdbc;

    @DynamicPropertySource
    static void properties(DynamicPropertyRegistry properties) {
        TicketPostgresqlProperties.register(properties);
        properties.add("spring.kafka.bootstrap-servers", () -> System.getenv("BUSINESS_KAFKA_TEST_BOOTSTRAP"));
    }

    @Test void postgresRollbackKeepsOffsetPendingAndRetryIssuesExactlyOnce() throws Exception {
        long booking = 980000 + Math.floorMod(UUID.randomUUID().getMostSignificantBits(), 1_000_000_000L);
        String payload = confirmation(booking, UUID.randomUUID());
        jdbc.execute("CREATE SEQUENCE kafka_test_insert_attempt");
        jdbc.execute("""
                CREATE FUNCTION kafka_test_reject_second_seat() RETURNS trigger LANGUAGE plpgsql AS $$
                BEGIN
                    IF NEW.booking_id = %d AND NEW.seat_index = 2 THEN
                        PERFORM nextval('kafka_test_insert_attempt');
                        RAISE check_violation USING MESSAGE = 'test-only write failure';
                    END IF;
                    RETURN NEW;
                END $$;
                """.formatted(booking));
        jdbc.execute("""
                CREATE TRIGGER kafka_test_reject_second_seat BEFORE INSERT ON tickets
                FOR EACH ROW EXECUTE FUNCTION kafka_test_reject_second_seat()
                """);
        var sent = kafka.send(TOPIC, Long.toString(booking), payload).get(15, TimeUnit.SECONDS).getRecordMetadata();
        var partition = new TopicPartition(TOPIC, sent.partition());
        try (var admin = Admin.create(Map.of("bootstrap.servers", System.getenv("BUSINESS_KAFKA_TEST_BOOTSTRAP")))) {
            try {
                await(() -> Boolean.TRUE.equals(jdbc.queryForObject("SELECT is_called FROM kafka_test_insert_attempt", Boolean.class)));
                assertThat(batches.existsById(booking)).isFalse();
                assertThat(tickets.findByBatchBookingIdOrderByLineIdAscSeatIndexAsc(booking)).isEmpty();
                var offsets = admin.listConsumerGroupOffsets(GROUP).partitionsToOffsetAndMetadata().get(10, TimeUnit.SECONDS);
                if (offsets.containsKey(partition)) assertThat(offsets.get(partition).offset()).isLessThanOrEqualTo(sent.offset());
            } finally {
                jdbc.execute("DROP TRIGGER kafka_test_reject_second_seat ON tickets");
            }
            await(() -> tickets.findByBatchBookingIdOrderByLineIdAscSeatIndexAsc(booking).size() == 3);
            listeners.stop();
            kafka.send(TOPIC, Long.toString(booking), payload).get(15, TimeUnit.SECONDS);
            kafka.send(TOPIC, Long.toString(booking), confirmation(booking, UUID.randomUUID())).get(15, TimeUnit.SECONDS);
            var marker = kafka.send(TOPIC, Long.toString(booking), "invalid-json").get(15, TimeUnit.SECONDS).getRecordMetadata();
            listeners.start();
            await(() -> Boolean.TRUE.equals(jdbc.queryForObject("""
                    SELECT EXISTS (SELECT 1 FROM ticket_kafka_rejections
                    WHERE topic = ? AND partition_id = ? AND record_offset = ? AND reason = 'INVALID_EVENT')
                    """, Boolean.class, TOPIC, marker.partition(), marker.offset())));
            assertThat(tickets.findByBatchBookingIdOrderByLineIdAscSeatIndexAsc(booking)).hasSize(3);
        }
    }

    private static void await(BooleanSupplier condition) throws InterruptedException {
        long deadline = System.nanoTime() + Duration.ofSeconds(30).toNanos();
        while (!condition.getAsBoolean() && System.nanoTime() < deadline) Thread.sleep(100);
        assertThat(condition.getAsBoolean()).isTrue();
    }
}
