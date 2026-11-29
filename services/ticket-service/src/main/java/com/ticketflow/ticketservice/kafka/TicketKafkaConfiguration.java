package com.ticketflow.ticketservice.kafka;

import org.slf4j.LoggerFactory;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.kafka.listener.DefaultErrorHandler;
import org.springframework.util.backoff.FixedBackOff;

@Configuration(proxyBeanMethods = false)
@ConditionalOnProperty(name = "ticketflow.ticket.business-enabled", havingValue = "true")
class TicketKafkaConfiguration {
    @Bean
    DefaultErrorHandler ticketKafkaErrorHandler() {
        var logger = LoggerFactory.getLogger(TicketKafkaConfiguration.class);
        // Keep the offset pending if the database cannot durably accept or quarantine this record.
        return new DefaultErrorHandler((record, failure) -> {
            logger.warn("Ticket Kafka record still pending after three attempts at partition {} offset {}",
                    record.partition(), record.offset());
            throw new IllegalStateException("TICKET_DATABASE_WRITE_PENDING");
        }, new FixedBackOff(1000, 2));
    }
}
