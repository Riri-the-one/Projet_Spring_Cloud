package com.ticketflow.bookingservice.entities;

public enum BookingStatus {

    RESERVING,
    PENDING,
    CONFIRMED,
    CANCELLED,
    EXPIRED;

    public boolean holdsSeats() {

        return this == PENDING
                || this == CONFIRMED;
    }
}