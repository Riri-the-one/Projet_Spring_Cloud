
package com.ticketflow.ticketservice.kafka;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HexFormat;
import org.apache.kafka.clients.consumer.ConsumerRecord;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

@Repository
@ConditionalOnProperty(name = "ticketflow.ticket.business-enabled", havingValue = "true")
class TicketKafkaRejections {
    private final JdbcTemplate jdbc;

    TicketKafkaRejections(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    void record(ConsumerRecord<String, String> record, String reason, Long cancelledBooking) {
        jdbc.update("""
                INSERT INTO ticket_kafka_rejections (topic, partition_id, record_offset, payload_hash, reason, cancelled_booking_id)
                VALUES (?, ?, ?, ?, ?, ?)
                ON CONFLICT (topic, partition_id, record_offset) DO NOTHING
                """, record.topic(), record.partition(), record.offset(), hash(record.value()), reason, cancelledBooking);
    }

    boolean hasDeferredCancellation(long bookingId) {
        return Boolean.TRUE.equals(jdbc.queryForObject("""
                SELECT EXISTS (SELECT 1 FROM ticket_kafka_rejections WHERE cancelled_booking_id = ?)
                """, Boolean.class, bookingId));
    }

    private String hash(String value) {
        try {
            byte[] bytes = String.valueOf(value).getBytes(StandardCharsets.UTF_8);
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(bytes));
        } catch (NoSuchAlgorithmException impossible) {
            throw new IllegalStateException("SHA-256 unavailable");
        }
    }
}
