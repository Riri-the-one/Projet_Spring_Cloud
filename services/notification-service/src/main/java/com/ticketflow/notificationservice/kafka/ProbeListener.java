package com.ticketflow.notificationservice.kafka;

import com.ticketflow.notificationservice.service.NotificationInbox;
import org.apache.kafka.clients.consumer.ConsumerRecord;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.kafka.annotation.KafkaListener;
import org.springframework.stereotype.Component;

@Component
@ConditionalOnProperty(name = "ticketflow.notification.ingress", havingValue = "probe")
public class ProbeListener {
    private final ProbeDecoder decoder;
    private final NotificationInbox inbox;
    private final KafkaQuarantine quarantine;

    public ProbeListener(ProbeDecoder decoder, NotificationInbox inbox, KafkaQuarantine quarantine) {
        this.decoder = decoder;
        this.inbox = inbox;
        this.quarantine = quarantine;
    }

    @KafkaListener(topics = "ticketflow.infra.notification.probe.v1", groupId = "${ticketflow.notification.probe-group:ticketflow-notification-probe-v1}")
    public void receive(ConsumerRecord<String, String> record) {
        try {
            inbox.accept(decoder.decode(record.value()));
        } catch (IllegalArgumentException invalid) {
            quarantine.record(record, "INVALID_PROBE");
        } catch (NotificationInbox.Conflict conflict) {
            quarantine.record(record, "EVENT_ID_CONFLICT");
        }
    }
}
