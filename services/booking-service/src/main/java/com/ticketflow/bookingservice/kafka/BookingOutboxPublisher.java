package com.ticketflow.bookingservice.kafka;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import tools.jackson.databind.ObjectMapper;

@Component
public class BookingOutboxPublisher {

    private static final Logger log =
            LoggerFactory.getLogger(BookingOutboxPublisher.class);

    private final BookingOutboxRepository repository;
    private final BookingEventProducer producer;
    private final ObjectMapper objectMapper;

    public BookingOutboxPublisher(
            BookingOutboxRepository repository,
            BookingEventProducer producer,
            ObjectMapper objectMapper
    ) {
        this.repository = repository;
        this.producer = producer;
        this.objectMapper = objectMapper;
    }

    @Scheduled(fixedDelay = 5000)
    public void publishPendingEvents() {

        for (BookingOutbox outbox :
                repository.findTop100ByPublishedAtIsNullOrderByCreatedAtAsc()) {

            try {
                KafkaEvent event = objectMapper.readValue(
                        outbox.getPayload(),
                        KafkaEvent.class
                );

                producer.publish(event);

                outbox.markPublished();
                repository.save(outbox);

                log.info("Booking event published: {}",
                        outbox.getEventId());

            } catch (Exception e) {
                log.error("Booking event publication failed", e);
                break;
            }
        }
    }
}