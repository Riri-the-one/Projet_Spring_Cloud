package com.ticketflow.paymentservice.clients;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClient;

@Component
public class BookingClient {

    private final RestClient restClient;

    public BookingClient(
            @Value("${booking.service.url:http://localhost:8083}")
            String bookingServiceUrl
    ) {
        this.restClient = RestClient.builder()
                .baseUrl(bookingServiceUrl)
                .build();
    }

    public BookingView getBooking(Long bookingId) {

        return restClient.get()
                .uri("/api/bookings/{id}", bookingId)
                .retrieve()
                .body(BookingView.class);
    }
}