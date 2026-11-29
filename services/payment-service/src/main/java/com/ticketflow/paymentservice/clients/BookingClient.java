package com.ticketflow.paymentservice.clients;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;
import org.springframework.http.client.SimpleClientHttpRequestFactory;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientResponseException;
import org.springframework.web.client.RestClientException;
import org.springframework.web.server.ResponseStatusException;
import org.springframework.http.HttpStatus;

@Component
public class BookingClient {

    private final RestClient restClient;

    public BookingClient(
            @Value("${booking.service.url:http://localhost:8083}")
            String bookingServiceUrl
    ) {

        SimpleClientHttpRequestFactory factory =
                new SimpleClientHttpRequestFactory();

        factory.setConnectTimeout(3000);
        factory.setReadTimeout(5000);

        this.restClient = RestClient.builder()
                .baseUrl(bookingServiceUrl)
                .requestFactory(factory)
                .build();
    }

    public BookingView getBooking(
            Long bookingId,
            String token
    ) {

        try {

            return restClient.get()
                    .uri("/api/bookings/{id}", bookingId)
                    .headers(headers ->
                            headers.setBearerAuth(token))
                    .retrieve()
                    .body(BookingView.class);

        } catch (RestClientResponseException ex) {

            int status = ex.getStatusCode().value();

            if (status == 404) {
                throw new ResponseStatusException(
                        HttpStatus.NOT_FOUND,
                        "Booking not found"
                );
            }

            if (status == 401) {
                throw new ResponseStatusException(
                        HttpStatus.UNAUTHORIZED
                );
            }

            if (status == 403) {
                throw new ResponseStatusException(
                        HttpStatus.FORBIDDEN
                );
            }

            throw new ResponseStatusException(
                    HttpStatus.SERVICE_UNAVAILABLE,
                    "Booking service unavailable"
            );

        } catch (RestClientException ex) {

            throw new ResponseStatusException(
                    HttpStatus.SERVICE_UNAVAILABLE,
                    "Booking service unavailable"
            );
        }
    }
}