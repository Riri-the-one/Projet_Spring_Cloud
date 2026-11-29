package com.ticketflow.bookingservice.clients;

import com.ticketflow.bookingservice.exceptions.UpstreamUnavailableException;
import com.fasterxml.jackson.annotation.JsonProperty;
import com.fasterxml.jackson.annotation.JsonIgnoreProperties;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.MediaType;
import org.springframework.http.client.SimpleClientHttpRequestFactory;
import org.springframework.stereotype.Component;
import org.springframework.util.LinkedMultiValueMap;
import org.springframework.web.client.RestClient;

@Component
public class BookingTokenClient {

    private final RestClient client;
    private final String tokenUrl;
    private final String clientId;
    private final String clientSecret;

    public BookingTokenClient(
            @Value("${ticketflow.booking.token-url}") String tokenUrl,
            @Value("${ticketflow.booking.client-id}") String clientId,
            @Value("${ticketflow.booking.client-secret}") String clientSecret
    ) {
        this.tokenUrl = tokenUrl;
        this.clientId = clientId;
        this.clientSecret = clientSecret;

        SimpleClientHttpRequestFactory factory =
                new SimpleClientHttpRequestFactory();

        factory.setConnectTimeout(3000);
        factory.setReadTimeout(5000);

        this.client = RestClient.builder()
                .requestFactory(factory)
                .build();
    }

    public String getToken() {

        try {
            if (clientId.isBlank() || clientSecret.isBlank()) {
                throw new IllegalStateException(
                        "Booking technical client is not configured"
                );
            }

            var form = new LinkedMultiValueMap<String, String>();

            form.add("grant_type", "client_credentials");

            TokenResponse response = client.post()
                    .uri(tokenUrl)
                    .headers(headers ->
                            headers.setBasicAuth(clientId, clientSecret))
                    .contentType(
                            MediaType.APPLICATION_FORM_URLENCODED
                    )
                    .body(form)
                    .retrieve()
                    .body(TokenResponse.class);

            if (response == null
                    || response.accessToken() == null
                    || response.accessToken().isBlank()) {
                throw new IllegalStateException(
                        "Technical token unavailable"
                );
            }

            return response.accessToken();

        } catch (RuntimeException ex) {
            throw new UpstreamUnavailableException(
                    "Keycloak", ex
            );
        }
    }

    @JsonIgnoreProperties(ignoreUnknown = true)
    public record TokenResponse(
            @JsonProperty("access_token")
            String accessToken
    ) {
    }
}