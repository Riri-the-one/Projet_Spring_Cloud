package com.ticketflow.bookingservice.kafka;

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

        long version = switch (eventType) {
            case "BookingCreated" -> 1L;
            case "PaymentRefundRequested" -> 3L;
            case "BookingConfirmed",
                 "BookingCancelled",
                 "BookingExpired" -> 2L;
            default -> throw new IllegalArgumentException(
                    "Unsupported booking event: " + eventType
            );
        };

        return new KafkaEvent(
                UUID.randomUUID(),
                eventType,
                1,
                "booking-service",
                Instant.now(),
                aggregateId,
                version,
                correlationId,
                data
        );
    }
}