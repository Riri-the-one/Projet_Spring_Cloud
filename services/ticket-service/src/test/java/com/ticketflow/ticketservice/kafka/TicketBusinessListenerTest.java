package com.ticketflow.ticketservice.kafka;

import static org.assertj.core.api.Assertions.*;
import static org.mockito.Mockito.*;

import com.ticketflow.ticketservice.TicketJwtSupport;
import com.ticketflow.ticketservice.repo.TicketBatchRepo;
import com.ticketflow.ticketservice.repo.TicketRepo;
import com.ticketflow.ticketservice.domain.Ticket;
import com.ticketflow.ticketservice.service.TicketIssuanceService;
import java.time.Clock;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicLong;
import org.apache.kafka.clients.consumer.ConsumerRecord;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.ApplicationContext;
import org.springframework.dao.TransientDataAccessResourceException;
import org.springframework.test.context.ActiveProfiles;

@SpringBootTest
@ActiveProfiles("demo-h2")
public class TicketBusinessListenerTest extends TicketJwtSupport {
    private static final AtomicLong BOOKINGS = new AtomicLong(870000);
    static final String TOPIC = "ticketflow.booking.events.v1";
    @Autowired TicketIssuanceService issuance;
    @Autowired TicketRepo tickets;
    @Autowired TicketBatchRepo batches;
    @Autowired ApplicationContext context;
    TicketKafkaRejections rejections = mock(TicketKafkaRejections.class);

    public static String confirmation(long booking, UUID id) {
        return """
                {"eventId":"%s","eventType":"BookingConfirmed","schemaVersion":1,"source":"booking-service",
                 "occurredAt":"2020-01-01T00:00:00Z","aggregateId":"%d","aggregateVersion":2,"correlationId":"test-confirmation",
                 "data":{"bookingId":%d,"customerId":53,"status":"CONFIRMED","paymentStatus":"SUCCEEDED","paymentId":"test-only",
                 "lines":[{"lineId":"a","eventId":42,"quantity":2,"validUntil":"2099-01-01T00:00:00Z"},
                          {"lineId":"b","eventId":43,"quantity":1,"validUntil":"2099-01-01T00:00:00Z"}]}}
                """.formatted(id, booking, booking);
    }

    static ConsumerRecord<String, String> record(long booking, long offset, String json) {
        return new ConsumerRecord<>(TOPIC, 0, offset, Long.toString(booking), json);
    }

    private TicketBusinessListener listener() {
        return new TicketBusinessListener(issuance, rejections, Clock.systemUTC());
    }

    @Test void defaultRuntimeHasNoBusinessListener() {
        assertThat(context.getBeansOfType(TicketBusinessListener.class)).isEmpty();
    }

    @Test void issuesPerLineAndReplaysByBookingAfterListenerRecreation() {
        long booking = BOOKINGS.incrementAndGet();
        var id = UUID.randomUUID();
        var first = record(booking, 1, confirmation(booking, id));
        listener().receive(first);
        var issued = tickets.findByBatchBookingIdOrderByLineIdAscSeatIndexAsc(booking);
        assertThat(issued).hasSize(3);
        listener().receive(first);
        listener().receive(record(booking, 2, confirmation(booking, UUID.randomUUID())));
        assertThat(tickets.findByBatchBookingIdOrderByLineIdAscSeatIndexAsc(booking)).extracting(Ticket::getId)
                .containsExactlyElementsOf(issued.stream().map(Ticket::getId).toList());
        verify(rejections, never()).record(any(), anyString(), any());
    }

    @ParameterizedTest
    @CsvSource(value = {"\"schemaVersion\":1|\"schemaVersion\":2", "SUCCEEDED|FAILED", "CONFIRMED|PENDING",
            "\"quantity\":2|\"quantity\":0", "\"quantity\":2|\"quantity\":\"2\"", "test-confirmation|",
            "BookingConfirmed|BookingExpired", "\"customerId\":53|\"customerId\":53,\"customerId\":54"}, delimiter = '|')
    void inadmissibleRecordsCannotIssue(String from, String to) {
        long booking = BOOKINGS.incrementAndGet();
        var record = record(booking, 1, confirmation(booking, UUID.randomUUID()).replace(from, to == null ? "" : to));
        listener().receive(record);
        assertThat(batches.existsById(booking)).isFalse();
        verify(rejections).record(eq(record), anyString(), isNull());
    }

    @Test void cancellationHoldBlocksLateConfirmation() {
        long booking = BOOKINGS.incrementAndGet();
        var json = confirmation(booking, UUID.randomUUID());
        var cancellation = record(booking, 1, json.replace("BookingConfirmed", "BookingCancelled").replace("CONFIRMED", "CANCELLED"));
        listener().receive(cancellation);
        verify(rejections).record(cancellation, "CANCELLATION_PENDING", booking);
        when(rejections.hasDeferredCancellation(booking)).thenReturn(true);
        var late = record(booking, 2, json);
        listener().receive(late);
        verify(rejections).record(late, "CANCELLATION_PENDING", null);
        assertThat(batches.existsById(booking)).isFalse();
    }

    @Test void databaseOutageMustEscapeTheListenerForRedelivery() {
        var unavailable = mock(TicketIssuanceService.class);
        when(unavailable.issue(any())).thenThrow(new TransientDataAccessResourceException("test outage"));
        long booking = BOOKINGS.incrementAndGet();
        var record = record(booking, 1, confirmation(booking, UUID.randomUUID()));
        var adapter = new TicketBusinessListener(unavailable, rejections, Clock.systemUTC());
        assertThatThrownBy(() -> adapter.receive(record)).isInstanceOf(TransientDataAccessResourceException.class);
        verify(rejections, never()).record(any(), anyString(), any());
    }
}
