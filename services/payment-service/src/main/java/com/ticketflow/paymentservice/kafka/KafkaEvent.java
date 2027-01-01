package com.ticketflow.paymentservice.kafka;

import java.time.Instant;
import java.util.Map;
import java.util.UUID;

public record KafkaEvent(
        UUID eventId,
        String eventType,
        int schemaVersion,
        String source,
        Instant occurredAt,
        String aggregateId,
        long aggregateVersion,
        String correlationId,
        Map<String, Object> data
) {

    public static KafkaEvent create(
            String eventType,
            String aggregateId,
            String correlationId,
            Map<String, Object> data
    ) {

        return new KafkaEvent(
                UUID.randomUUID(),
                eventType,
                1,
                "payment-service",
                Instant.now(),
                aggregateId,
                1L,
                correlationId,
                data
        );
    }
}