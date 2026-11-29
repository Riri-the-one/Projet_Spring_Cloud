package com.ticketflow.paymentservice.clients;

import java.math.BigDecimal;
import java.time.Instant;

public record BookingView(
        Long id,
        Long customerId,
        BigDecimal totalPrice,
        String status,
        Instant expiresAt
) {
}