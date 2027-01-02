package com.ticketflow.bookingservice.kafka;

import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.stereotype.Component;
import tools.jackson.databind.ObjectMapper;
import java.util.concurrent.TimeUnit;

@Component
public class BookingEventProducer {

    private final KafkaTemplate<String, String> kafkaTemplate;
    private final ObjectMapper objectMapper;

    public BookingEventProducer(
            KafkaTemplate<String, String> kafkaTemplate,
            ObjectMapper objectMapper
    ) {
        this.kafkaTemplate = kafkaTemplate;
        this.objectMapper = objectMapper;
    }

    public void publish(KafkaEvent event) {
        try {
            kafkaTemplate.send(
                    "PaymentRefundRequested".equals(event.eventType())
                            ? "ticketflow.payment.refunds.v1" : "ticketflow.booking.events.v1",
                    event.aggregateId(),
                    objectMapper.writeValueAsString(event)
            ).get(35, TimeUnit.SECONDS);

        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new IllegalStateException("Kafka interrupted", e);
        } catch (Exception e) {
            throw new IllegalStateException("Kafka publication failed", e);
        }
    }
}