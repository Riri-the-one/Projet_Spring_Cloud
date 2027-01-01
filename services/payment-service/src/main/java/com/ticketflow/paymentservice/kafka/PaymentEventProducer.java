package com.ticketflow.paymentservice.kafka;

import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.stereotype.Component;
import tools.jackson.databind.ObjectMapper;
import java.util.concurrent.TimeUnit;

@Component
public class PaymentEventProducer {

    private final KafkaTemplate<String, String> kafkaTemplate;
    private final ObjectMapper objectMapper;

    public PaymentEventProducer(
            KafkaTemplate<String, String> kafkaTemplate,
            ObjectMapper objectMapper
    ) {
        this.kafkaTemplate = kafkaTemplate;
        this.objectMapper = objectMapper;
    }

    public void publish(Long bookingId, KafkaEvent event) {
        try {
            kafkaTemplate.send(
                    "ticketflow.payment.events.v1",
                    bookingId.toString(),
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