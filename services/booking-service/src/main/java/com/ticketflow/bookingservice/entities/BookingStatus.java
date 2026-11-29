package com.ticketflow.bookingservice.entities;

public enum BookingStatus {

    PENDING,
    CONFIRMED,
    CANCELLED,
    EXPIRED;

    public boolean holdsSeats() {
        return this == PENDING || this == CONFIRMED;
    }
}