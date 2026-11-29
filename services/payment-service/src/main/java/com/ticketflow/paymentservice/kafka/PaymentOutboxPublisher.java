package com.ticketflow.paymentservice.kafka;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import tools.jackson.databind.ObjectMapper;

@Component
public class PaymentOutboxPublisher {

    private static final Logger log =
            LoggerFactory.getLogger(PaymentOutboxPublisher.class);

    private final PaymentOutboxRepository repository;
    private final PaymentEventProducer producer;
    private final ObjectMapper objectMapper;

    public PaymentOutboxPublisher(
            PaymentOutboxRepository repository,
            PaymentEventProducer producer,
            ObjectMapper objectMapper
    ) {
        this.repository = repository;
        this.producer = producer;
        this.objectMapper = objectMapper;
    }

    @Scheduled(fixedDelay = 5000)
    public void publishPendingEvents() {

        for (PaymentOutbox outbox :
                repository.findTop100ByPublishedAtIsNullOrderByCreatedAtAsc()) {

            try {
                KafkaEvent event = objectMapper.readValue(
                        outbox.getPayload(),
                        KafkaEvent.class
                );

                producer.publish(outbox.getBookingId(), event);

                outbox.markPublished();
                repository.save(outbox);

                log.info("Event published: {}", outbox.getEventId());

            } catch (Exception e) {
                log.error(
                        "Kafka publication failed for event {}",
                        outbox.getEventId(),
                        e
                );
                break;
            }
        }
    }
}