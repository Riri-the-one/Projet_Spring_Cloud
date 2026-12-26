package com.ticketflow.apigateway;

import static org.assertj.core.api.Assertions.assertThat;

import com.sun.net.httpserver.HttpServer;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import org.junit.jupiter.api.Test;
import org.springframework.boot.builder.SpringApplicationBuilder;
import org.springframework.cloud.gateway.route.RouteDefinitionLocator;

/** TP3 : le dépôt Git de configuration ne déclare qu'une route ; il ne doit pas effacer les autres. */
class RemoteConfigurationTest {

    private static final String REMOTE = """
            {"name":"api-gateway","profiles":["default"],"propertySources":[{"name":"api-gateway.yml","source":{
              "remote.marker":"read",
              "spring.cloud.gateway.server.webflux.routes[0].id":"customer-service",
              "spring.cloud.gateway.server.webflux.routes[0].uri":"lb://customer-service",
              "spring.cloud.gateway.server.webflux.routes[0].predicates[0]":"Path=/api/customers/**"}}]}
            """;

    @Test
    void remoteRoutesDoNotReplaceVersionedRoutes() throws Exception {
        HttpServer server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext("/", exchange -> {
            byte[] body = REMOTE.getBytes(StandardCharsets.UTF_8);
            exchange.getResponseHeaders().add("Content-Type", "application/json");
            exchange.sendResponseHeaders(200, body.length);
            exchange.getResponseBody().write(body);
            exchange.close();
        });
        server.start();
        try (var context = new SpringApplicationBuilder(ApiGatewayApplication.class).run(
                // La vraie configuration, pas celle des tests qui désactive Config Server.
                "--spring.config.location=file:src/main/resources/application.yml", "--server.port=0", "--eureka.client.enabled=false", "--spring.cloud.config.enabled=true",
                "--CONFIG_SERVER_URL=http://127.0.0.1:" + server.getAddress().getPort())) {
            assertThat(context.getEnvironment().getProperty("remote.marker")).isEqualTo("read");
            assertThat(context.getBean(RouteDefinitionLocator.class).getRouteDefinitions()
                    .map(route -> route.getUri().toString()).collectList().block())
                    .contains("lb://customer-service", "lb://event-service", "lb://booking-service",
                            "lb://ticket-service", "lb://notification-service", "lb://payment-service");
        } finally {
            server.stop(0);
        }
    }
}
