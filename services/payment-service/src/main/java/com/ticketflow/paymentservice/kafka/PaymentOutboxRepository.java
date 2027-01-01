package com.ticketflow.paymentservice.kafka;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;

import java.util.List;
import java.util.UUID;

@Repository
public interface PaymentOutboxRepository
        extends JpaRepository<PaymentOutbox, UUID> {

    List<PaymentOutbox>
    findTop100ByPublishedAtIsNullOrderByCreatedAtAsc();

}