
package com.ticketflow.ticketservice.kafka;

import static com.ticketflow.ticketservice.kafka.BusinessEnvelope.*;

import com.ticketflow.ticketservice.domain.BookingConfirmation;
import com.ticketflow.ticketservice.service.ConfirmationConflictException;
import com.ticketflow.ticketservice.service.TicketIssuanceService;
import java.time.Clock;
import java.util.ArrayList;
import org.apache.kafka.clients.consumer.ConsumerRecord;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.kafka.annotation.KafkaListener;
import org.springframework.stereotype.Component;

@Component
@ConditionalOnProperty(name = "ticketflow.ticket.business-enabled", havingValue = "true")
public class TicketBusinessListener {
    private final TicketIssuanceService issuance;
    private final TicketKafkaRejections rejections;
    private final Clock clock;

    public TicketBusinessListener(TicketIssuanceService issuance, TicketKafkaRejections rejections, Clock clock) {
        this.issuance = issuance;
        this.rejections = rejections;
        this.clock = clock;
    }

    @KafkaListener(topics = "ticketflow.booking.events.v1", groupId = "ticketflow-ticket-business-v1")
    public void receive(ConsumerRecord<String, String> record) {
        try {
            var event = read(record.key(), record.value());
            if (!"booking-service".equals(event.source()) || event.time().isAfter(clock.instant().plusSeconds(30))) {
                throw invalid();
            }
            switch (event.type()) {
                case "BookingConfirmed" -> confirm(record, event);
                case "BookingCancelled" -> deferCancellation(record, event);
                default -> rejections.record(record, "UNSUPPORTED_TYPE", null);
            }
        } catch (IllegalArgumentException invalid) {
            rejections.record(record, "INVALID_EVENT", null);
        } catch (ConfirmationConflictException conflict) {
            rejections.record(record, "CONFIRMATION_CONFLICT", null);
        }
    }

    private void confirm(ConsumerRecord<String, String> record, BusinessEnvelope event) {
        var confirmation = confirmation(event);
        if (rejections.hasDeferredCancellation(event.bookingId())) {
            rejections.record(record, "CANCELLATION_PENDING", null);
            return;
        }
        issuance.issue(confirmation);
    }

    private void deferCancellation(ConsumerRecord<String, String> record, BusinessEnvelope event) {
        positive(event.data(), "customerId");
        if (!"CANCELLED".equals(string(event.data(), "status", 20))) throw invalid();
        // Fail closed if this booking later receives a confirmation. Tickets already issued are untouched.
        rejections.record(record, "CANCELLATION_PENDING", event.bookingId());
    }

    private BookingConfirmation confirmation(BusinessEnvelope event) {
        var data = event.data();
        var lines = data.path("lines");
        if (!lines.isArray() || lines.size() < 1 || lines.size() > 100) throw invalid();
        var decoded = new ArrayList<BookingConfirmation.Line>(lines.size());
        for (var line : lines) {
            long quantity = positive(line, "quantity");
            if (quantity > 1000) throw invalid();
            decoded.add(new BookingConfirmation.Line(string(line, "lineId", 64), positive(line, "eventId"),
                    (int) quantity, instant(line, "validUntil")));
        }
        return new BookingConfirmation(event.id(), 1, event.source(), event.bookingId(),
                positive(data, "customerId"), event.version(), string(data, "status", 20),
                string(data, "paymentStatus", 20), string(data, "paymentId", 128), event.time(), decoded);
    }
}
