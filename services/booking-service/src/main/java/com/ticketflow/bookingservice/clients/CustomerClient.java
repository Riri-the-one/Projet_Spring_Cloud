package com.ticketflow.bookingservice.clients;

import com.ticketflow.bookingservice.exceptions.ResourceNotFoundException;
import com.ticketflow.bookingservice.exceptions.UpstreamUnavailableException;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientException;
import org.springframework.web.client.RestClientResponseException;

@Component
public class CustomerClient {

    private final RestClient restClient;

    public CustomerClient(
            @Value("${customer.service.url:http://localhost:8081}")
            String customerServiceUrl
    ) {
        this.restClient = RestClient.builder()
                .baseUrl(customerServiceUrl)
                .build();
    }

    public Long resolveCustomerId(String token) {

        try {

            CustomerIdentityView customer = restClient.get()
                    .uri("/internal/customers/me")
                    .headers(headers -> headers.setBearerAuth(token))
                    .retrieve()
                    .body(CustomerIdentityView.class);

            if (customer == null || customer.customerId() == null) {
                throw new ResourceNotFoundException(
                        "Customer profile not found"
                );
            }

            return customer.customerId();

        } catch (RestClientResponseException ex) {

            if (ex.getStatusCode().value() == 404) {
                throw new ResourceNotFoundException(
                        "Customer profile not found"
                );
            }

            throw new UpstreamUnavailableException(
                    "customer service", ex
            );

        } catch (RestClientException ex) {

            throw new UpstreamUnavailableException(
                    "customer service", ex
            );
        }
    }
}