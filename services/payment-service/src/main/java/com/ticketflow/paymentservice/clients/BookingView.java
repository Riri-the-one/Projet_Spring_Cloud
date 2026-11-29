package com.ticketflow.paymentservice.clients;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;

import java.math.BigDecimal;
import java.time.Instant;

@JsonIgnoreProperties(ignoreUnknown = true)
public record BookingView(
        Long id,
        Long customerId,
        BigDecimal totalPrice,
        String status,
        Instant expiresAt
) {
}