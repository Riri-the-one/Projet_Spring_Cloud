package com.ticketflow.bookingservice.kafka;

import org.apache.kafka.clients.consumer.ConsumerRecord;
import org.springframework.kafka.annotation.KafkaListener;
import org.springframework.stereotype.Component;
import tools.jackson.databind.ObjectMapper;

@Component
public class PaymentEventConsumer {

    private final ObjectMapper objectMapper;
    private final PaymentEventHandler handler;

    public PaymentEventConsumer(
            ObjectMapper objectMapper,
            PaymentEventHandler handler
    ) {
        this.objectMapper = objectMapper;
        this.handler = handler;
    }

    @KafkaListener(
            topics = "ticketflow.payment.events.v1",
            groupId = "ticketflow-booking-v1"
    )
    public void consume(
            ConsumerRecord<String, String> record
    ) throws Exception {

        KafkaEvent event = objectMapper.readValue(
                record.value(),
                KafkaEvent.class
        );

        if (event.schemaVersion() != 1
                || event.aggregateVersion() <= 0
                || event.eventId() == null
                || event.occurredAt() == null
                || event.data() == null
                || !"payment-service".equals(event.source())) {

            throw new IllegalArgumentException(
                    "Invalid payment event envelope"
            );
        }

        Object bookingId = event.data().get("bookingId");

        if (bookingId == null
                || !bookingId.toString().matches("[1-9][0-9]*")
                || !bookingId.toString().equals(event.aggregateId())
                || !bookingId.toString().equals(record.key())) {

            throw new IllegalArgumentException(
                    "Invalid booking correlation"
            );
        }

        switch (event.eventType()) {

            case "PaymentSucceeded" -> {

                if (!"SUCCEEDED".equals(
                        event.data().get("status"))) {

                    throw new IllegalArgumentException(
                            "Invalid payment status"
                    );
                }

                handler.handleSuccess(event);
            }

            case "PaymentFailed" -> {

                if (!"FAILED".equals(
                        event.data().get("status"))) {

                    throw new IllegalArgumentException(
                            "Invalid payment status"
                    );
                }

                handler.handleFailure(event);
            }

            default -> throw new IllegalArgumentException(
                    "Unsupported payment event"
            );
        }
    }
}