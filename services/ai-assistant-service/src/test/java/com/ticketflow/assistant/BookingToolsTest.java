package com.ticketflow.assistant;

import static org.assertj.core.api.Assertions.*;
import com.sun.net.httpserver.HttpServer;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicReference;
import org.junit.jupiter.api.*;
import org.springframework.ai.support.ToolCallbacks;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.server.ResponseStatusException;

class BookingToolsTest {
    HttpServer server;
    BookingTools tools;
    AtomicReference<String> request = new AtomicReference<>();
    int status = 200;
    String body = """
        [{"id":7,"eventId":4,"customerId":11223,"eventTitle":"Concert","quantity":2,
          "totalPrice":300,"status":"CONFIRMED","createdAt":"2027-01-01T10:00:00Z"}]
        """;

    @BeforeEach void start() throws Exception {
        server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext("/", exchange -> {
            request.set(exchange.getRequestMethod()+" "+exchange.getRequestURI()+" "+
                    exchange.getRequestHeaders().getFirst("Authorization"));
            byte[] bytes = body.getBytes(StandardCharsets.UTF_8);
            exchange.getResponseHeaders().set("Content-Type", "application/json");
            exchange.sendResponseHeaders(status, bytes.length);
            exchange.getResponseBody().write(bytes);
            exchange.close();
        });
        server.start();
        tools = new BookingTools("http://127.0.0.1:"+server.getAddress().getPort());
    }

    @AfterEach void stop() { server.stop(0); }

    private Jwt jwt(String... roles) {
        return Jwt.withTokenValue("private-test").header("alg","RS256").subject("salma")
                .claim("realm_access", Map.of("roles", List.of(roles))).build();
    }

    @Test void readsOnlyWithCallerToken() {
        var definition = ToolCallbacks.from(tools)[0].getToolDefinition();
        assertThat(definition.name()).isEqualTo("myBookings");
        assertThat(definition.inputSchema()).doesNotContain("jwt","customerId","context");
        assertThat(tools.reply(jwt("CUSTOMER"), "Quelles sont mes réservations ?").orElseThrow())
                .contains("Concert","CONFIRMED","300").doesNotContain("11223","private-test");
        assertThat(request.get()).isEqualTo("GET /api/bookings Bearer private-test");
    }

    @Test void noCrossAccountOrMutation() {
        for (var q : List.of("Montre-moi les réservations de Bob", "Paie ma réservation", "Annule mes réservations"))
            assertThat(tools.reply(jwt("CUSTOMER"), q)).isEmpty();
        for (var user : List.of(jwt("CUSTOMER","ADMIN"), jwt("ORGANIZER"), jwt()))
            assertThatThrownBy(() -> tools.reply(user,"Mes réservations ?"))
                    .isInstanceOf(ResponseStatusException.class);
        assertThat(request.get()).isNull();
    }

    @Test void emptyResultsAndOutageAreDistinct() {
        body = "[]";
        assertThat(tools.reply(jwt("CUSTOMER"), "My bookings?")).contains("No bookings.");
        status = 503;
        assertThatThrownBy(() -> tools.reply(jwt("CUSTOMER"), "Mes réservations"))
                .isInstanceOf(AssistantUnavailableException.class);
    }
}
