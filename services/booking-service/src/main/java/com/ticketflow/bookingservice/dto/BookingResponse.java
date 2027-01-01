package com.ticketflow.bookingservice.dto;

import com.ticketflow.bookingservice.entities.Booking;
import com.ticketflow.bookingservice.entities.BookingStatus;

import java.math.BigDecimal;
import java.time.Instant;

public record BookingResponse(

        Long id,
        Long eventId,
        String eventTitle,
        Long customerId,
        int quantity,
        BigDecimal unitPrice,
        BigDecimal totalPrice,
        BookingStatus status,
        Instant createdAt,
        Instant expiresAt

) {

    public static BookingResponse from(Booking booking) {

        return new BookingResponse(
                booking.getId(),
                booking.getEventId(),
                booking.getEventTitle(),
                booking.getCustomerId(),
                booking.getQuantity(),
                booking.getUnitPrice(),
                booking.getTotalPrice(),
                booking.getStatus(),
                booking.getCreatedAt(),
                booking.getExpiresAt()
        );
    }
}