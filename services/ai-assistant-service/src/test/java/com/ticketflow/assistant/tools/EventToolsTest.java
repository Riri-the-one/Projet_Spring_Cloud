package com.ticketflow.assistant.tools;

import com.sun.net.httpserver.HttpServer;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.util.Map;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.ai.chat.model.ToolContext;
import static org.assertj.core.api.Assertions.assertThat;

class EventToolsTest {
    private HttpServer gateway;
    private EventTools tools;
    private final AtomicReference<String> authorization = new AtomicReference<>();
    private final AtomicReference<String> query = new AtomicReference<>();
    private final AtomicInteger requests = new AtomicInteger();
    private final ToolContext context = new ToolContext(Map.of(EventTools.ACCESS_TOKEN, "test-user-token"));

    @BeforeEach
    void start() throws Exception {
        gateway = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        gateway.createContext("/api/events", exchange -> {
            try (exchange) {
                requests.incrementAndGet();
                authorization.set(exchange.getRequestHeaders().getFirst("Authorization"));
                query.set(exchange.getRequestURI().getRawQuery());
                String row = """
                        {"id":1,"title":"Jazz","venue":"Rabat","startsAt":"2030-01-01T10:00:00Z",
                         "price":150,"status":"PUBLISHED","remainingSeats":0,"categorie":"CONCERT",
                         "organizer":"private","description":"untrusted"}
                        """;
                String path = exchange.getRequestURI().getPath();
                int code = path.endsWith("/2") ? 404 : 200;
                String body = path.endsWith("/1") ? row : path.endsWith("/2") ? "{}" : "[" + row + "]";
                byte[] bytes = body.getBytes(StandardCharsets.UTF_8);
                exchange.getResponseHeaders().set("Content-Type", "application/json");
                exchange.sendResponseHeaders(code, bytes.length);
                exchange.getResponseBody().write(bytes);
            }
        });
        gateway.start();
        tools = new EventTools("http://127.0.0.1:" + gateway.getAddress().getPort());
    }

    @AfterEach void stop() { gateway.stop(0); }

    @Test
    void searchUsesCurrentUserTokenAndEscapesFilters() {
        var result = tools.searchEvents("Jazz&venue=Other", "Rabat", null, null,
                null, null, "CONCERT", 0, context);
        assertThat(authorization.get()).isEqualTo("Bearer test-user-token");
        assertThat(query.get()).contains("keyword=Jazz%26venue%3DOther", "venue=Rabat", "categorie=CONCERT");
        assertThat(result.status()).isEqualTo("OK");
        assertThat(result.events()).hasSize(1);
        assertThat(result.events().getFirst().remainingSeats()).isZero();
        assertThat(result.toString()).doesNotContain("private", "untrusted", "test-user-token");
    }

    @Test
    void stockLookupAndMissingEvent() {
        assertThat(tools.getRemainingSeats(1, context).events().getFirst().remainingSeats()).isZero();
        assertThat(tools.getEvent(2, context).status()).isEqualTo("Événement introuvable");
        assertThat(tools.getEvent(0, context).events()).isEmpty();
    }

    @Test
    void noNetworkWithoutContextOrWithInvalidFilters() {
        assertThat(tools.getEvent(1, new ToolContext(Map.of())).events()).isEmpty();
        assertThat(tools.searchEvents(null, null, null, null, null, null, "BAD", 0, context).events()).isEmpty();
        assertThat(requests.get()).isZero();
    }

    @Test
    void springAiToolSchemaDoesNotExposeTheTokenContext() {
        var callbacks = org.springframework.ai.tool.method.MethodToolCallbackProvider.builder()
                .toolObjects(tools).build().getToolCallbacks();
        assertThat(callbacks).extracting(callback -> callback.getToolDefinition().name())
                .containsExactlyInAnyOrder("search_events", "get_event", "get_remaining_seats");
        assertThat(callbacks).allSatisfy(callback -> assertThat(callback.getToolDefinition().inputSchema())
                .doesNotContain("accessToken", "context", "token"));
    }
}
