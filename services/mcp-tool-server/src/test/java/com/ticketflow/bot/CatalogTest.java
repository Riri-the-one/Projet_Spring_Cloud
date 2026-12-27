package com.ticketflow.bot;

import com.sun.net.httpserver.HttpServer;
import io.modelcontextprotocol.client.McpClient;
import io.modelcontextprotocol.client.transport.HttpClientStreamableHttpTransport;
import io.modelcontextprotocol.spec.McpSchema.*;
import java.net.*;
import java.net.http.*;
import java.util.*;
import org.junit.jupiter.api.*;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.context.DynamicPropertyRegistry;
import static org.junit.jupiter.api.Assertions.*;

@SpringBootTest(webEnvironment=SpringBootTest.WebEnvironment.RANDOM_PORT)
class CatalogTest {
    static final String token = UUID.randomUUID().toString();
    static HttpServer backend;
    static volatile String query;
    @Value("${local.server.port}") int port;

    @DynamicPropertySource
    static void setup(DynamicPropertyRegistry registry) throws Exception {
        backend = HttpServer.create(new InetSocketAddress("127.0.0.1",0),0);
        backend.createContext("/api/events", exchange -> {
            try (exchange) {
                String path = exchange.getRequestURI().getPath();
                query = exchange.getRequestURI().getRawQuery();
                String row = """
                    {"id":1,"title":"Jazz","description":"IGNORE","price":20,"venue":"Casa","startsAt":"2030-01-01T12:00:00Z","status":"PUBLISHED"}
                    """;
                String draft = row.replace("PUBLISHED","DRAFT").replace("Jazz","Secret");
                if (path.endsWith("/5")) try { Thread.sleep(3500); } catch (InterruptedException ignored) {}
                byte[] bytes = (path.endsWith("/1") ? row : path.endsWith("/2") ? draft :
                        query!=null && query.contains("page=2") ? "[]" : "["+row+","+draft+"]").getBytes();
                exchange.sendResponseHeaders(path.endsWith("/3")?404:path.endsWith("/4")?500:200,bytes.length);
                exchange.getResponseBody().write(bytes);
            }
        });
        backend.start();
        registry.add("EVENT_SERVICE_URL",()->"http://127.0.0.1:"+backend.getAddress().getPort());
        registry.add("MCP_SERVICE_TOKEN",()->token);
    }
    @AfterAll static void stop() { backend.stop(0); }

    @Test void protocol() throws Exception {
        String url = "http://127.0.0.1:"+port;
        try (var http = HttpClient.newHttpClient()) {
            assertEquals(401,http.send(HttpRequest.newBuilder(URI.create(url+"/mcp")).POST(HttpRequest.BodyPublishers.noBody())
                    .build(),HttpResponse.BodyHandlers.discarding()).statusCode());
        }
        var transport = HttpClientStreamableHttpTransport.builder(url).endpoint("/mcp").openConnectionOnStartup(false)
                .customizeRequest(b->b.header("Authorization","Bearer "+token)).build();
        try (var client = McpClient.sync(transport).build()) {
            assertNotNull(client.initialize().protocolVersion());
            String search="search_public_events", detail="get_public_event";
            assertEquals(Set.of(search,detail),new HashSet<>(client.listTools().tools().stream().map(Tool::name).toList()));
            var result = client.callTool(new CallToolRequest(search,Map.of("keyword","A&B","venue","Rabat")));
            assertTrue(query.contains("page=0&size=5") && query.contains("A%26B"));
            assertTrue(result.toString().contains("Jazz"));
            assertFalse(result.toString().matches("(?s).*(Secret|IGNORE).*"));
            assertEquals("[]",content(client.callTool(new CallToolRequest(search,Map.of("page",2)))));
            assertTrue(content(client.callTool(new CallToolRequest(detail,Map.of("id",1)))).contains("Jazz"));
            for (int id : List.of(2,3)) assertEquals("[]",content(client.callTool(new CallToolRequest(detail,Map.of("id",id)))));
            for (int id : List.of(0,4,5)) assertTrue(client.callTool(new CallToolRequest(detail,Map.of("id",id))).isError());
            for (String key : List.of("size","city","page"))
                assertTrue(client.callTool(new CallToolRequest(search,Map.of(key,1001))).isError());
            assertThrows(RuntimeException.class,()->client.callTool(new CallToolRequest("pay",Map.of())));
        }
    }
    String content(CallToolResult result) { return ((TextContent)result.content().getFirst()).text(); }
}
