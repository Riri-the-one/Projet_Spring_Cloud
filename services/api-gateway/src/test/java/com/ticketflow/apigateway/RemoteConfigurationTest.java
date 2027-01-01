package com.ticketflow.apigateway;

import static org.assertj.core.api.Assertions.assertThat;

import com.sun.net.httpserver.HttpServer;
import java.net.InetSocketAddress;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import org.junit.jupiter.api.Test;
import org.springframework.boot.builder.SpringApplicationBuilder;
import org.springframework.cloud.gateway.route.Route;
import org.springframework.cloud.gateway.route.RouteLocator;

/** TP3 : les routes du dépôt Git priment sur les nôtres, sans effacer celles qu'il ne déclare pas. */
class RemoteConfigurationTest {

    /** Comme le vrai dépôt (une seule route, avec son filtre), mais vers une adresse reconnaissable. */
    private static final String REMOTE = """
            {"name":"api-gateway","profiles":["default"],"propertySources":[{"name":"api-gateway.yml","source":{
              "spring.cloud.gateway.server.webflux.routes[0].id":"event-service",
              "spring.cloud.gateway.server.webflux.routes[0].uri":"http://127.0.0.1:%d",
              "spring.cloud.gateway.server.webflux.routes[0].predicates[0]":"Path=/api/events/**",
              "spring.cloud.gateway.server.webflux.routes[0].filters[0]":"AddResponseHeader=X-Served-By, api-gateway"}}]}
            """;

    @Test
    void gitRoutesWinAndMissingOnesAreKept() throws Exception {
        HttpServer server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        int remotePort = server.getAddress().getPort();
        server.createContext("/", exchange -> {
            boolean backend = exchange.getRequestURI().getPath().startsWith("/api/events");
            byte[] body = (backend ? "servi par la route Git" : REMOTE.formatted(remotePort)).getBytes(StandardCharsets.UTF_8);
            exchange.getResponseHeaders().add("Content-Type", backend ? "text/plain" : "application/json");
            exchange.sendResponseHeaders(200, body.length);
            exchange.getResponseBody().write(body);
            exchange.close();
        });
        server.start();
        try (var context = new SpringApplicationBuilder(ApiGatewayApplication.class).run(
                // La vraie configuration, pas celle des tests qui désactive Config Server.
                "--spring.config.location=file:src/main/resources/application.yml", "--server.port=0", "--eureka.client.enabled=false", "--spring.cloud.config.enabled=true",
                "--CONFIG_SERVER_URL=http://127.0.0.1:" + remotePort)) {
            var routes = context.getBean(RouteLocator.class).getRoutes().collectList().block();
            assertThat(routes).extracting(Route::getId)
                    .doesNotHaveDuplicates()
                    .startsWith("event-service") // évaluée avant les routes de secours
                    .contains("customer-service", "booking-service", "payment-service", "ticket-reads", "ticket-validity",
                            "notification-reads", "notification-preferences");
            assertThat(routes.getFirst().getUri()).isEqualTo(URI.create("http://127.0.0.1:" + remotePort));

            var gateway = "http://127.0.0.1:" + context.getEnvironment().getProperty("local.server.port");
            var response = HttpClient.newHttpClient().send(HttpRequest.newBuilder(URI.create(gateway + "/api/events")).build(),
                    HttpResponse.BodyHandlers.ofString());
            assertThat(response.body()).isEqualTo("servi par la route Git");
            assertThat(response.headers().allValues("X-Served-By")).containsExactly("api-gateway");
        } finally {
            server.stop(0);
        }
    }
}
