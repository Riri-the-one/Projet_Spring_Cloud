package com.ticketflow.bookingservice;

import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;
import com.ticketflow.bookingservice.clients.CustomerClient;
import com.ticketflow.bookingservice.clients.EventClient;
import com.ticketflow.bookingservice.clients.EventStockClient;
import com.ticketflow.bookingservice.clients.EventView;

import feign.FeignException;

import java.io.IOException;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.MediaType;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.jwt.JwtDecoder;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;

import static org.assertj.core.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@SpringBootTest(properties = {
        "eureka.client.enabled=false",
        "spring.kafka.listener.auto-startup=false",
        "spring.cloud.openfeign.client.config.default.read-timeout=500"
})
@AutoConfigureMockMvc
class EventClientContractTest {

    private static final ExecutorService EXECUTOR =
            Executors.newCachedThreadPool();

    private static final HttpServer EVENT_SERVICE =
            startFakeEventService();

    @Autowired
    EventClient client;

    @Autowired
    MockMvc mockMvc;

    @MockitoBean
    CustomerClient customers;

    @MockitoBean
    EventStockClient stock;

    @MockitoBean
    JwtDecoder jwtDecoder;

    @BeforeEach
    void configureAuthentication() {

        Jwt jwt = Jwt.withTokenValue("customer-42")
                .header("alg", "RS256")
                .subject("customer-42")
                .issuedAt(Instant.now())
                .expiresAt(Instant.now().plusSeconds(3600))
                .audience(List.of("ticketflow-api"))
                .claim(
                        "realm_access",
                        Map.of("roles", List.of("CUSTOMER"))
                )
                .build();

        when(jwtDecoder.decode("customer-42"))
                .thenReturn(jwt);

        when(customers.resolveCustomerId("customer-42"))
                .thenReturn(42L);
    }

    @DynamicPropertySource
    static void eventServiceUrl(
            DynamicPropertyRegistry registry
    ) {

        registry.add(
                "ticketflow.clients.event-service.url",
                () -> "http://localhost:"
                        + EVENT_SERVICE.getAddress().getPort()
        );
    }

    @AfterAll
    static void stopFakeEventService() {

        EVENT_SERVICE.stop(0);

        EXECUTOR.shutdownNow();
    }

    private static HttpServer startFakeEventService() {

        try {

            HttpServer server = HttpServer.create(
                    new InetSocketAddress("localhost", 0),
                    0
            );

            server.setExecutor(EXECUTOR);

            server.createContext(
                    "/api/events/",
                    EventClientContractTest::handle
            );

            server.start();

            return server;

        } catch (IOException e) {

            throw new IllegalStateException(e);
        }
    }

    private static void handle(HttpExchange exchange)
            throws IOException {

        String id = exchange.getRequestURI()
                .getPath()
                .substring("/api/events/".length());

        switch (id) {

            case "1" -> reply(
                    exchange,
                    200,
                    event(1, "PUBLISHED")
            );

            case "2" -> reply(
                    exchange,
                    404,
                    "{\"title\":\"Not Found\",\"status\":404}"
            );

            case "3" -> {

                sleep(2000);

                reply(
                        exchange,
                        200,
                        event(3, "PUBLISHED")
                );
            }

            case "4" -> reply(
                    exchange,
                    500,
                    "{\"title\":\"Internal Server Error\",\"status\":500}"
            );

            case "5" -> reply(
                    exchange,
                    200,
                    event(5, "PUBLISHED")
            );

            default -> reply(exchange, 404, "{}");
        }
    }

    private static String event(long id, String status) {

        return """
                {
                  "id":%d,
                  "title":"Jazz night",
                  "description":"Live",
                  "venue":"Casablanca",
                  "startsAt":"%s",
                  "price":150.00,
                  "capacity":10,
                  "status":"%s",
                  "createdAt":"%s"
                }
                """.formatted(
                id,
                Instant.now().plus(30, ChronoUnit.DAYS),
                status,
                Instant.now()
        );
    }

    private static void reply(
            HttpExchange exchange,
            int code,
            String json
    ) throws IOException {

        byte[] bytes =
                json.getBytes(StandardCharsets.UTF_8);

        exchange.getResponseHeaders()
                .add("Content-Type", "application/json");

        try {

            exchange.sendResponseHeaders(code, bytes.length);

            exchange.getResponseBody().write(bytes);

        } catch (IOException clientGaveUp) {

            // Expected when the HTTP client times out.

        } finally {

            exchange.close();
        }
    }

    private static void sleep(long millis) {

        try {

            Thread.sleep(millis);

        } catch (InterruptedException e) {

            Thread.currentThread().interrupt();
        }
    }

    private MockHttpServletRequestBuilder bookingRequest(
            long eventId,
            int quantity
    ) {

        return post("/api/bookings")
                .header(
                        "Authorization",
                        "Bearer customer-42"
                )
                .header(
                        "Idempotency-Key",
                        UUID.randomUUID().toString()
                )
                .contentType(MediaType.APPLICATION_JSON)
                .content(
                        "{\"eventId\":" + eventId
                                + ",\"quantity\":" + quantity + "}"
                );
    }

    @Test
    void readsAnEventOfAnotherServiceOverHttp() {

        EventView event = client.get(1L);

        assertThat(event.id()).isEqualTo(1L);

        assertThat(event.title()).isEqualTo("Jazz night");

        assertThat(event.status()).isEqualTo("PUBLISHED");

        assertThat(event.capacity()).isEqualTo(10);

        assertThat(event.price())
                .isEqualByComparingTo("150.00");

        assertThat(event.startsAt())
                .isAfter(Instant.now());
    }

    @Test
    void anUnknownEventBecomesAFeign404() {

        // The circuit breaker wraps the Feign exception.
        assertThatThrownBy(() -> client.get(2L))
                .cause()
                .isInstanceOfSatisfying(
                        FeignException.class,
                        e -> assertThat(e.status()).isEqualTo(404)
                );
    }

    @Test
    void aSlowServiceIsCutOffByTheReadTimeout() {

        long begin = System.nanoTime();

        assertThatThrownBy(() -> client.get(3L))
                .cause()
                .isInstanceOf(FeignException.class);

        long elapsedMillis =
                (System.nanoTime() - begin) / 1_000_000;

        assertThat(elapsedMillis)
                .as("HTTP request must respect the read timeout")
                .isLessThan(1500);
    }

    @Test
    void bookingWorksWithTheRealEventClient()
            throws Exception {

        mockMvc.perform(bookingRequest(5L, 2))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.customerId").value(42))
                .andExpect(jsonPath("$.status").value("PENDING"))
                .andExpect(jsonPath("$.eventTitle").value("Jazz night"))
                .andExpect(jsonPath("$.totalPrice").value(300.0));

        verify(stock).reserve(
                eq(5L),
                anyString(),
                eq(2)
        );
    }

    @Test
    void aFailingOrSlowEventServiceGives503AndAMissingOneGives404()
            throws Exception {

        for (int broken : new int[]{3, 4}) {

            mockMvc.perform(bookingRequest(broken, 1))
                    .andExpect(status().isServiceUnavailable());
        }

        mockMvc.perform(bookingRequest(2L, 1))
                .andExpect(status().isNotFound());

        verifyNoInteractions(stock);
    }
}