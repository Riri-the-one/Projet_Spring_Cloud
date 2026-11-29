package com.ticketflow.bookingservice.dto;

import jakarta.validation.constraints.*;

public record BookingRequest(

        @NotNull
        @Positive
        Long eventId,

        @Min(1)
        @Max(10)
        int quantity

) {
}