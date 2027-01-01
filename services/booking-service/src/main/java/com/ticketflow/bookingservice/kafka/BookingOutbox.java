package com.ticketflow.bookingservice.kafka;

import jakarta.persistence.*;
import java.time.Instant;
import java.util.UUID;

@Entity
@Table(name = "booking_outbox")
public class BookingOutbox {

    @Id
    @Column(name = "event_id")
    private UUID eventId;

    @Column(nullable = false)
    private Long bookingId;

    @Column(nullable = false, length = 100)
    private String eventType;

    @Column(nullable = false, columnDefinition = "TEXT")
    private String payload;

    @Column(nullable = false)
    private Instant createdAt;

    private Instant publishedAt;

    protected BookingOutbox() {
    }

    public BookingOutbox(Long bookingId, KafkaEvent event, String payload) {
        this.eventId = event.eventId();
        this.bookingId = bookingId;
        this.eventType = event.eventType();
        this.payload = payload;
        this.createdAt = Instant.now();
    }

    public UUID getEventId() {
        return eventId;
    }

    public Long getBookingId() {
        return bookingId;
    }

    public String getEventType() {
        return eventType;
    }

    public String getPayload() {
        return payload;
    }

    public Instant getCreatedAt() {
        return createdAt;
    }

    public Instant getPublishedAt() {
        return publishedAt;
    }

    public void markPublished() {
        this.publishedAt = Instant.now();
    }
}