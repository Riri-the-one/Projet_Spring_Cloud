package com.ticketflow.bookingservice.clients;

import com.ticketflow.bookingservice.exceptions.BookingRuleException;
import com.ticketflow.bookingservice.exceptions.ResourceNotFoundException;
import com.ticketflow.bookingservice.exceptions.UpstreamUnavailableException;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.client.SimpleClientHttpRequestFactory;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientException;
import org.springframework.web.client.RestClientResponseException;

import java.util.Map;

@Component
public class EventStockClient {

    private final RestClient client;
    private final BookingTokenClient tokenClient;

    public EventStockClient(
            BookingTokenClient tokenClient,
            @Value("${ticketflow.clients.event-service.url}")
            String eventServiceUrl
    ) {

        this.tokenClient = tokenClient;

        SimpleClientHttpRequestFactory factory =
                new SimpleClientHttpRequestFactory();

        factory.setConnectTimeout(3000);
        factory.setReadTimeout(5000);

        this.client = RestClient.builder()
                .baseUrl(eventServiceUrl)
                .requestFactory(factory)
                .build();
    }

    public void reserve(
            Long eventId,
            String requestId,
            int quantity
    ) {

        String token = tokenClient.getToken();

        try {

            client.put()
                    .uri(
                            "/internal/events/{eventId}/seat-holds/{requestId}",
                            eventId,
                            requestId
                    )
                    .headers(headers ->
                            headers.setBearerAuth(token))
                    .body(Map.of("quantity", quantity))
                    .retrieve()
                    .toBodilessEntity();

        } catch (RestClientResponseException ex) {

            if (ex.getStatusCode().value() == 409) {
                throw new BookingRuleException(
                        "Seats unavailable or reservation conflict"
                );
            }

            if (ex.getStatusCode().value() == 404) {
                throw new ResourceNotFoundException(
                        "Event not found"
                );
            }

            throw new UpstreamUnavailableException(
                    "event service", ex
            );

        } catch (RestClientException ex) {

            throw new UpstreamUnavailableException(
                    "event service", ex
            );
        }
    }

    public void release(
            Long eventId,
            String requestId
    ) {

        String token = tokenClient.getToken();

        try {

            client.delete()
                    .uri(
                            "/internal/events/{eventId}/seat-holds/{requestId}",
                            eventId,
                            requestId
                    )
                    .headers(headers ->
                            headers.setBearerAuth(token))
                    .retrieve()
                    .toBodilessEntity();

        } catch (RestClientException ex) {

            throw new UpstreamUnavailableException(
                    "event service", ex
            );
        }
    }
}