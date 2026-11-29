package com.ticketflow.paymentservice.kafka;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import tools.jackson.databind.ObjectMapper;

@Service
public class PaymentOutboxService {

    private final PaymentOutboxRepository repository;
    private final ObjectMapper objectMapper;

    public PaymentOutboxService(
            PaymentOutboxRepository repository,
            ObjectMapper objectMapper
    ) {
        this.repository = repository;
        this.objectMapper = objectMapper;
    }

    @Transactional
    public void saveEvent(Long bookingId, KafkaEvent event) {

        try {
            String payload = objectMapper.writeValueAsString(event);

            PaymentOutbox outbox = new PaymentOutbox(
                    bookingId,
                    event,
                    payload
            );

            repository.save(outbox);

        } catch (Exception e) {
            throw new IllegalStateException(
                    "Erreur d'enregistrement Outbox", e
            );
        }
    }
}