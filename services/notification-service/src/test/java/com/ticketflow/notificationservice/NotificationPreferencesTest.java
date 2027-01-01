package com.ticketflow.notificationservice;

import static org.assertj.core.api.Assertions.assertThat;

import com.nimbusds.jwt.SignedJWT;
import com.sun.net.httpserver.HttpServer;
import com.ticketflow.notificationservice.domain.Notification.Status;
import com.ticketflow.notificationservice.domain.NotificationCommand;
import com.ticketflow.notificationservice.domain.NotificationCommand.Kind;
import com.ticketflow.notificationservice.repo.NotificationRepo;
import com.ticketflow.notificationservice.repo.ReceiptRepo;
import com.ticketflow.notificationservice.service.DeliveryWorker;
import com.ticketflow.notificationservice.service.NotificationInbox;
import com.ticketflow.notificationservice.service.NotificationStream;
import java.net.InetSocketAddress;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Instant;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicLong;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.context.event.ApplicationEvents;
import org.springframework.test.context.event.RecordApplicationEvents;

/** FR-014: a customer turns the optional notifications off; the essential ones are always delivered. */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT,
        properties = "ticketflow.notification.simulated-fail-first=0")
@ActiveProfiles("demo-h2")
@RecordApplicationEvents
class NotificationPreferencesTest extends NotificationJwtSupport {
    private static final String PATH = "/api/notifications/preferences";
    private static final AtomicLong CUSTOMERS = new AtomicLong(System.currentTimeMillis());
    /** Customer service stand-in: the subject of the forwarded token is the customer ID. */
    private static final HttpServer CUSTOMER = customerService();

    private static HttpServer customerService() {
        try {
            var server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
            server.createContext("/internal/customers/me", exchange -> {
                String subject = "";
                try {
                    subject = SignedJWT.parse(exchange.getRequestHeaders().getFirst("Authorization").substring(7))
                            .getJWTClaimsSet().getSubject();
                } catch (java.text.ParseException invalid) { /* answered as a missing profile */ }
                boolean known = subject.matches("\\d+");
                byte[] body = (known ? "{\"customerId\":" + subject + "}" : "{}").getBytes();
                exchange.getResponseHeaders().add("Content-Type", "application/json");
                exchange.sendResponseHeaders(known ? 200 : 404, body.length);
                exchange.getResponseBody().write(body);
                exchange.close();
            });
            server.start();
            Runtime.getRuntime().addShutdownHook(new Thread(() -> server.stop(0)));
            return server;
        } catch (java.io.IOException ex) {
            throw new ExceptionInInitializerError(ex);
        }
    }

    @DynamicPropertySource
    static void customer(DynamicPropertyRegistry properties) {
        properties.add("ticketflow.customer-url", () -> "http://127.0.0.1:" + CUSTOMER.getAddress().getPort());
    }

    @Value("${local.server.port}") int port;
    @Autowired NotificationInbox inbox;
    @Autowired DeliveryWorker worker;
    @Autowired NotificationRepo notifications;
    @Autowired ReceiptRepo receipts;
    @Autowired ApplicationEvents events;

    private final long me = CUSTOMERS.incrementAndGet();
    private final String token = tokenFor(Long.toString(me), "CUSTOMER");

    private HttpResponse<String> call(String method, String path, String body, String bearer) throws Exception {
        var request = HttpRequest.newBuilder(URI.create("http://127.0.0.1:" + port + path))
                .header("Content-Type", "application/json").header("X-Customer-Id", "1")
                .method(method, body == null ? HttpRequest.BodyPublishers.noBody() : HttpRequest.BodyPublishers.ofString(body));
        if (bearer != null) request.header("Authorization", "Bearer " + bearer);
        return HttpClient.newHttpClient().send(request.build(), HttpResponse.BodyHandlers.ofString());
    }

    private void choose(boolean cancellations, boolean live) throws Exception {
        var body = "{\"cancellations\":%s,\"live\":%s}".formatted(cancellations, live);
        var response = call("PUT", PATH, body, token);
        assertThat(response.statusCode()).isEqualTo(200);
        assertThat(response.body()).isEqualTo(body);
        assertThat(call("GET", PATH, null, token).body()).isEqualTo(body);
    }

    private UUID deliver(Kind kind) {
        var command = new NotificationCommand(UUID.randomUUID(), 7, me, kind, Instant.now());
        inbox.accept(command);
        worker.deliver(command.eventId());
        inbox.accept(command); // Kafka replay: must never conflict nor deliver twice.
        worker.deliver(command.eventId());
        return command.eventId();
    }

    private Status status(UUID id) { return notifications.findById(id).orElseThrow().getStatus(); }
    private long pushed(UUID id) {
        return events.stream(NotificationStream.Sent.class).filter(sent -> sent.eventId().equals(id)).count();
    }

    @Test
    void everythingIsEnabledByDefault() throws Exception {
        assertThat(call("GET", PATH, null, token).body()).isEqualTo("{\"cancellations\":true,\"live\":true}");
        var id = deliver(Kind.CANCELLATION);
        assertThat(status(id)).isEqualTo(Status.SENT);
        assertThat(pushed(id)).isEqualTo(1);
    }

    @Test
    void unsubscribedCustomerKeepsOnlyEssentialMessages() throws Exception {
        choose(false, false);
        var cancellation = deliver(Kind.CANCELLATION);
        var confirmation = deliver(Kind.CONFIRMATION);
        var failure = deliver(Kind.FAILURE);

        assertThat(status(cancellation)).isEqualTo(Status.SKIPPED);
        assertThat(receipts.existsById(cancellation)).isFalse();
        assertThat(status(confirmation)).isEqualTo(Status.SENT);
        assertThat(status(failure)).isEqualTo(Status.SENT);
        assertThat(pushed(confirmation) + pushed(failure) + pushed(cancellation)).isZero();
        assertThat(call("GET", "/api/notifications/me", null, token).body())
                .contains(confirmation.toString(), failure.toString()).doesNotContain(cancellation.toString());
    }

    @Test
    void enablingAgainAppliesToTheNextMessagesOnly() throws Exception {
        choose(false, true);
        var skipped = deliver(Kind.CANCELLATION);
        choose(true, true);
        worker.deliver(skipped);
        assertThat(status(skipped)).isEqualTo(Status.SKIPPED);
        assertThat(status(deliver(Kind.CANCELLATION))).isEqualTo(Status.SENT);
    }

    @Test
    void oneCustomerCannotChangeAnother() throws Exception {
        choose(false, false);
        var other = tokenFor(Long.toString(CUSTOMERS.incrementAndGet()), "CUSTOMER");
        assertThat(call("GET", PATH, null, other).body()).isEqualTo("{\"cancellations\":true,\"live\":true}");
    }

    @Test
    void accessRules() throws Exception {
        String body = "{\"cancellations\":false,\"live\":false}";
        assertThat(call("PUT", PATH, body, null).statusCode()).isEqualTo(401);
        assertThat(call("PUT", PATH, body, tokenFor("1", "ORGANIZER")).statusCode()).isEqualTo(403);
        assertThat(call("PUT", PATH, body, tokenFor("no-profile", "CUSTOMER")).statusCode()).isEqualTo(404);
    }

    @ParameterizedTest
    @ValueSource(strings = {"{}", "{\"live\":false}", "{\"cancellations\":null,\"live\":true}"})
    void incompleteChoiceIsRefused(String body) throws Exception {
        assertThat(call("PUT", PATH, body, token).statusCode()).isEqualTo(400);
    }
}
