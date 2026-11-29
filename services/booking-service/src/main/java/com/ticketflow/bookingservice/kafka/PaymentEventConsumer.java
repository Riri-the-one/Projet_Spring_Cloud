package com.ticketflow.bookingservice.kafka;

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
    public void consume(String message) throws Exception {

        KafkaEvent event = objectMapper.readValue(
                message,
                KafkaEvent.class
        );

        if (event.schemaVersion() != 1) {
            throw new IllegalArgumentException(
                    "Unsupported event version"
            );
        }

        switch (event.eventType()) {

            case "payment.succeeded" ->
                    handler.handleSuccess(event);

            case "payment.failed" ->
                    handler.handleFailure(event);

            default ->
                    throw new IllegalArgumentException(
                            "Unsupported payment event"
                    );
        }
    }
}