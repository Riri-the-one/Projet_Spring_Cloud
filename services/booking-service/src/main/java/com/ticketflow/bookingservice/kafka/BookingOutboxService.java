package com.ticketflow.bookingservice.kafka;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import tools.jackson.databind.ObjectMapper;

@Service
public class BookingOutboxService {

    private final BookingOutboxRepository repository;
    private final ObjectMapper objectMapper;

    public BookingOutboxService(
            BookingOutboxRepository repository,
            ObjectMapper objectMapper
    ) {
        this.repository = repository;
        this.objectMapper = objectMapper;
    }

    @Transactional
    public void saveEvent(Long bookingId, KafkaEvent event) {
        try {
            String payload = objectMapper.writeValueAsString(event);

            repository.save(
                    new BookingOutbox(bookingId, event, payload)
            );

        } catch (Exception e) {
            throw new IllegalStateException(
                    "Cannot save booking event", e
            );
        }
    }
}