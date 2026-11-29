package com.ticketflow.bookingservice.entities;

import com.ticketflow.bookingservice.exceptions.BookingRuleException;
import jakarta.persistence.*;
import java.math.BigDecimal;
import java.time.Instant;

@Entity
@Table(name = "bookings")
public class Booking {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(nullable = false)
    private Long eventId;

    @Column(nullable = false, length = 150)
    private String eventTitle;

    @Column(nullable = false)
    private Long customerId;

    @Column(nullable = false)
    private int quantity;

    @Column(nullable = false, precision = 10, scale = 2)
    private BigDecimal unitPrice;

    @Column(nullable = false, precision = 12, scale = 2)
    private BigDecimal totalPrice;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 20)
    private BookingStatus status = BookingStatus.PENDING;

    @Column(nullable = false, updatable = false)
    private Instant createdAt;

    private Instant validUntil;

    private Instant expiresAt;

    protected Booking() {
    }

    public Booking(Long eventId, String eventTitle,
                   Long customerId, int quantity,
                   BigDecimal unitPrice, Instant createdAt) {

        if (quantity < 1) {
            throw new IllegalArgumentException(
                    "quantity must be at least 1"
            );
        }

        this.eventId = eventId;
        this.eventTitle = eventTitle;
        this.customerId = customerId;
        this.quantity = quantity;
        this.unitPrice = unitPrice;
        this.totalPrice = unitPrice.multiply(
                BigDecimal.valueOf(quantity)
        );
        this.createdAt = createdAt;
        this.expiresAt = createdAt.plusSeconds(900);
    }

    public boolean confirm() {

        if (status != BookingStatus.PENDING) {
            return false;
        }

        status = BookingStatus.CONFIRMED;
        return true;
    }

    public void cancel() {

        if (status == BookingStatus.CANCELLED
                || status == BookingStatus.EXPIRED) {
            throw new BookingRuleException(
                    "The booking is already cancelled or expired"
            );
        }

        status = BookingStatus.CANCELLED;
    }

    public boolean expire(Instant now) {

        if (status != BookingStatus.PENDING) {
            return false;
        }

        if (expiresAt == null || now.isBefore(expiresAt)) {
            return false;
        }

        status = BookingStatus.EXPIRED;
        return true;
    }

    public void setValidUntil(Instant validUntil) {
        this.validUntil = validUntil;
    }

    public void setExpiresAt(Instant expiresAt) {
        this.expiresAt = expiresAt;
    }

    public Instant getValidUntil() {
        return validUntil;
    }

    public Instant getExpiresAt() {
        return expiresAt;
    }

    public Long getId() { return id; }

    public Long getEventId() { return eventId; }

    public String getEventTitle() { return eventTitle; }

    public Long getCustomerId() { return customerId; }

    public int getQuantity() { return quantity; }

    public BigDecimal getUnitPrice() { return unitPrice; }

    public BigDecimal getTotalPrice() { return totalPrice; }

    public BookingStatus getStatus() { return status; }

    public Instant getCreatedAt() { return createdAt; }
}