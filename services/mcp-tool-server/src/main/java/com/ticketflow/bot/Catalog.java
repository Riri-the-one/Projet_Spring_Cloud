package com.ticketflow.bot;

import io.modelcontextprotocol.server.*;
import io.modelcontextprotocol.server.McpStatelessServerFeatures.SyncToolSpecification;
import io.modelcontextprotocol.server.transport.HttpServletStatelessServerTransport;
import io.modelcontextprotocol.spec.McpSchema.*;
import io.modelcontextprotocol.json.McpJsonMapper;
import jakarta.servlet.Filter;
import jakarta.servlet.http.*;
import java.net.*;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.util.*;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.boot.web.servlet.ServletRegistrationBean;
import org.springframework.context.annotation.Bean;
import tools.jackson.databind.*;

@SpringBootApplication
public class Catalog {
    public static void main(String[] args) { SpringApplication.run(Catalog.class, args); }

    @Bean
    Filter auth(@Value("${MCP_SERVICE_TOKEN}") String token) {
        if (token.isBlank()) throw new IllegalArgumentException("MCP_SERVICE_TOKEN");
        return (request, response, chain) -> {
            var r = (HttpServletRequest) request;
            if (!r.getRequestURI().equals("/actuator/health") &&
                    (!("Bearer " + token).equals(r.getHeader("Authorization")) || r.getHeader("Origin") != null)) {
                ((HttpServletResponse) response).setStatus(401);
                return;
            }
            chain.doFilter(request, response);
        };
    }

    @Bean
    ServletRegistrationBean<HttpServletStatelessServerTransport> transport() {
        var servlet = HttpServletStatelessServerTransport.builder().messageEndpoint("/mcp")
                .jsonMapper(McpJsonMapper.getDefault()).build();
        return new ServletRegistrationBean<>(servlet, "/mcp");
    }

    @Bean
    McpStatelessSyncServer server(ServletRegistrationBean<HttpServletStatelessServerTransport> registration) {
        return McpServer.sync(registration.getServlet()).serverInfo("ticketflow","1.0")
                .capabilities(ServerCapabilities.builder().tools(false).build())
                .tools(tool("search_public_events", """
                    {"type":"object","additionalProperties":false,"properties":{
                    "keyword":{"type":"string","minLength":1,"maxLength":80},
                    "venue":{"type":"string","minLength":1,"maxLength":80},
                    "page":{"type":"integer","minimum":0,"maximum":1000},
                    "size":{"type":"integer","minimum":1,"maximum":10}}}
                    """, false), tool("get_public_event", """
                    {"type":"object","additionalProperties":false,"required":["id"],
                    "properties":{"id":{"type":"integer","minimum":1}}}
                    """, true)).build();
    }

    @Value("${EVENT_SERVICE_URL:http://127.0.0.1:8082}") String event;
    private final HttpClient http = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(1)).build();
    private final ObjectMapper json = new ObjectMapper();

    SyncToolSpecification tool(String name, String schema, boolean detail) {
        var spec = Tool.builder().name(name).inputSchema(McpJsonMapper.getDefault(), schema).build();
        return new SyncToolSpecification(spec, (context, request) -> {
            try {
                return CallToolResult.builder().addTextContent(read(detail, request.arguments())).isError(false).build();
            } catch (IllegalArgumentException ex) {
                return CallToolResult.builder().addTextContent("INVALID_ARGUMENTS").isError(true).build();
            } catch (Exception ex) {
                return CallToolResult.builder().addTextContent("EVENT_UNAVAILABLE").isError(true).build();
            }
        });
    }

    static long number(Object n, long min, long max) {
        if (!(n instanceof Integer || n instanceof Long)) throw new IllegalArgumentException();
        long value = ((Number)n).longValue();
        if (value < min || value > max) throw new IllegalArgumentException();
        return value;
    }

    String read(boolean detail, Map<String,Object> args) throws Exception {
        if (args == null) args = Map.of();
        String path = event + "/api/events";
        long size = 1, id = 0;
        if (detail) {
            if (args.size() != 1) throw new IllegalArgumentException();
            id = number(args.get("id"), 1, Long.MAX_VALUE);
            path += "/" + id;
        } else {
            if (!Set.of("page","size","keyword","venue").containsAll(args.keySet())) throw new IllegalArgumentException();
            size = number(args.getOrDefault("size",5), 1, 10);
            path += "?page=" + number(args.getOrDefault("page",0),0,1000) + "&size=" + size;
            for (String key : List.of("keyword","venue")) {
                if (!args.containsKey(key)) continue;
                if (!(args.get(key) instanceof String s) || s.isBlank() || s.length()>80)
                    throw new IllegalArgumentException();
                path += "&" + key + "=" + URLEncoder.encode(s, java.nio.charset.StandardCharsets.UTF_8);
            }
        }
        var response = http.send(HttpRequest.newBuilder(URI.create(path)).timeout(Duration.ofSeconds(3)).build(),
                HttpResponse.BodyHandlers.ofInputStream());
        try (var body = response.body()) {
            if (detail && response.statusCode()==404) return "[]";
            if (response.statusCode()!=200) throw new java.io.IOException();
            var bytes = java.util.concurrent.CompletableFuture.supplyAsync(() -> {
                try { return body.readNBytes(131073); }
                catch (java.io.IOException e) { throw new java.io.UncheckedIOException(e); }
            }).get(2, java.util.concurrent.TimeUnit.SECONDS);
            if (bytes.length>131072) throw new java.io.IOException();
            var data = json.readTree(bytes);
            if (detail ? !data.isObject() : !data.isArray()) throw new java.io.IOException();
            var result = json.createArrayNode();
            for (JsonNode row : detail ? List.of(data) : data.values()) {
                if (!"PUBLISHED".equals(row.path("status").asString(""))) continue;
                if (!row.path("id").isIntegralNumber() || row.get("id").asLong()<1 ||
                        detail && row.get("id").asLong()!=id || !row.path("price").isNumber() ||
                        !row.path("title").isString() || !row.path("venue").isString() ||
                        !row.path("startsAt").isString()) throw new java.io.IOException();
                var item = result.addObject();
                for (String key : List.of("id","title","venue","startsAt","price")) item.set(key,row.get(key));
                if (result.size()==size) break;
            }
            return result.toString();
        }
    }
}
