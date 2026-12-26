package com.ticketflow.bookingservice;

import com.sun.net.httpserver.HttpServer;
import com.ticketflow.bookingservice.clients.EventClient;
import io.github.resilience4j.circuitbreaker.CallNotPermittedException;
import java.net.InetSocketAddress;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.security.oauth2.jwt.JwtDecoder;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.context.bean.override.mockito.MockitoBean;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.assertj.core.api.Assertions.catchThrowable;

/** TP5 with the shipped configuration: if the breaker is switched off by mistake, this test fails. */
@SpringBootTest(properties = {"eureka.client.enabled=false", "spring.kafka.listener.auto-startup=false"})
class CircuitBreakerTest {

    private static final AtomicInteger CALLS = new AtomicInteger();
    private static final HttpServer EVENT_SERVICE = start();

    @Autowired EventClient events;
    @MockitoBean JwtDecoder jwtDecoder;

    private static HttpServer start() {
        try {
            HttpServer server = HttpServer.create(new InetSocketAddress("localhost", 0), 0);
            server.createContext("/api/events/", exchange -> {
                CALLS.incrementAndGet();
                exchange.sendResponseHeaders(exchange.getRequestURI().getPath().endsWith("/404") ? 404 : 500, -1);
                exchange.close();
            });
            server.start();
            return server;
        } catch (java.io.IOException ex) {
            throw new IllegalStateException(ex);
        }
    }

    @DynamicPropertySource
    static void eventService(DynamicPropertyRegistry registry) {
        registry.add("ticketflow.clients.event-service.url",
                () -> "http://localhost:" + EVENT_SERVICE.getAddress().getPort());
    }

    @AfterAll
    static void stop() {
        EVENT_SERVICE.stop(0);
    }

    @Test
    void unknownEventsNeverOpenTheCircuitButFiveFailuresDo() {
        for (int i = 0; i < 12; i++) catchThrowable(() -> events.get(404L));
        assertThat(CALLS).hasValue(12);

        CALLS.set(0);
        for (int i = 0; i < 5; i++) catchThrowable(() -> events.get(1L));
        assertThat(CALLS).hasValue(5);

        // Open: rejected at once, without any request to event-service.
        assertThatThrownBy(() -> events.get(1L)).hasRootCauseInstanceOf(CallNotPermittedException.class);
        assertThat(CALLS).hasValue(5);
    }
}
