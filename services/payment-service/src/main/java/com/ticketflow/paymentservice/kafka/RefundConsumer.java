package com.ticketflow.paymentservice.kafka;

import com.ticketflow.paymentservice.repos.PaymentRepo;
import org.apache.kafka.clients.consumer.ConsumerRecord;
import org.springframework.kafka.annotation.KafkaListener;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;
import tools.jackson.databind.ObjectMapper;
import java.math.BigDecimal;

@Component
public class RefundConsumer {
    private final PaymentRepo payments;
    private final ObjectMapper mapper;

    public RefundConsumer(PaymentRepo payments, ObjectMapper mapper) {
        this.payments = payments;
        this.mapper = mapper;
    }

    @Transactional
    @KafkaListener(topics = "ticketflow.payment.refunds.v1", groupId = "ticketflow-refunds-v1")
    public void consume(ConsumerRecord<String, String> record) {
        KafkaEvent event = mapper.readValue(record.value(), KafkaEvent.class);
        if (!"booking-service".equals(event.source()) || event.schemaVersion() != 1
                || !"PaymentRefundRequested".equals(event.eventType())
                || !"EXPIRED".equals(event.data().get("status"))
                || !event.aggregateId().equals(record.key())
                || !event.aggregateId().equals(event.data().get("bookingId").toString())) {
            throw new IllegalArgumentException("Invalid refund request");
        }
        Long paymentId = Long.valueOf(event.data().get("paymentId").toString());
        var payment = payments.findByIdAndBookingId(paymentId, Long.valueOf(record.key()))
                .orElseThrow(() -> new IllegalStateException("Payment not found"));
        if (payment.getAmount().compareTo(new BigDecimal(event.data().get("amount").toString())) != 0) {
            throw new IllegalArgumentException("Incorrect refund amount");
        }
        payment.refund();
    }
}
