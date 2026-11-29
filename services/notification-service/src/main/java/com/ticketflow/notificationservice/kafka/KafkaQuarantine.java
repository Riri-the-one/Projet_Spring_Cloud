package com.ticketflow.notificationservice.kafka;

import com.ticketflow.notificationservice.domain.Quarantine;
import com.ticketflow.notificationservice.repo.QuarantineRepo;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.Clock;
import java.util.HexFormat;
import org.apache.kafka.clients.consumer.ConsumerRecord;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.stereotype.Component;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

@Component
class KafkaQuarantine {
    private final QuarantineRepo quarantine;
    private final TransactionTemplate tx;
    private final Clock clock;

    KafkaQuarantine(QuarantineRepo quarantine, PlatformTransactionManager manager, Clock clock) {
        this.quarantine = quarantine;
        this.tx = new TransactionTemplate(manager);
        this.clock = clock;
    }
    void record(ConsumerRecord<String, String> record, String reason) {
        String hash;
        try {
            byte[] bytes = String.valueOf(record.value()).getBytes(StandardCharsets.UTF_8);
            hash = HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(bytes));
        } catch (NoSuchAlgorithmException impossible) {
            throw new IllegalStateException("SHA-256 unavailable");
        }
        try {
            tx.executeWithoutResult(status -> {
                if (!exists(record)) {
                    quarantine.saveAndFlush(new Quarantine(record.topic(), record.partition(), record.offset(),
                            hash, reason, clock.instant()));
                }
            });
        } catch (DataIntegrityViolationException concurrent) {
            if (!Boolean.TRUE.equals(tx.execute(status -> exists(record)))) throw concurrent;
        }
    }

    private boolean exists(ConsumerRecord<String, String> record) {
        return quarantine.existsByTopicAndPartitionAndOffset(record.topic(), record.partition(), record.offset());
    }
}
