package com.ticketflow.bot;

import io.modelcontextprotocol.client.McpClient;
import io.modelcontextprotocol.client.transport.HttpClientStreamableHttpTransport;
import io.modelcontextprotocol.spec.McpSchema.*;
import java.net.URI;
import java.net.http.*;
import java.time.Duration;
import java.util.Map;
import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.context.annotation.Bean;
import org.springframework.core.env.Environment;
import tools.jackson.databind.json.JsonMapper;

@SpringBootApplication
public class Bot {
    public static void main(String[] args) { SpringApplication.run(Bot.class,args); }
    static final JsonMapper JSON = JsonMapper.shared();
    static final HttpClient HTTP = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(2)).build();

    static String required(Environment env, String key) {
        String value = env.getRequiredProperty(key);
        if (value.isBlank()) throw new IllegalArgumentException(key);
        return value;
    }

    @Bean
    Assistant.Reader reader(Environment env) {
        String token = required(env,"MCP_SERVICE_TOKEN");
        if (token.equals(required(env,"TELEGRAM_WEBHOOK_SECRET"))) throw new IllegalArgumentException("Secrets distincts requis");
        String url = env.getProperty("MCP_SERVER_URL","http://127.0.0.1:8090");
        return (tool,args) -> {
            var transport = HttpClientStreamableHttpTransport.builder(url).endpoint("/mcp")
                    .openConnectionOnStartup(false).connectTimeout(Duration.ofSeconds(2))
                    .customizeRequest(b -> b.header("Authorization","Bearer "+token)).build();
            try (var client = McpClient.sync(transport).initializationTimeout(Duration.ofSeconds(4))
                    .requestTimeout(Duration.ofSeconds(6)).build()) {
                client.initialize();
                var result = client.callTool(new CallToolRequest(tool,args));
                if (Boolean.TRUE.equals(result.isError())) throw new IllegalStateException();
                return ((TextContent)result.content().getFirst()).text();
            }
        };
    }

    @Bean
    Assistant.Model model(Environment env) {
        return switch (env.getProperty("AI_PROVIDER","mock")) {
            case "mock" -> Assistant::mock;
            case "openai" -> cloud(required(env,"LLM_BASE_URL"),required(env,"LLM_MODEL"),required(env,"LLM_API_KEY"));
            default -> throw new IllegalArgumentException("AI_PROVIDER");
        };
    }

    static Assistant.Model cloud(String base,String model,String key) {
        URI uri = URI.create(base+"/chat/completions");
        if (!"https".equals(uri.getScheme()) && !"127.0.0.1".equals(uri.getHost())) throw new IllegalArgumentException("LLM_BASE_URL");
        if ("api.groq.com".equalsIgnoreCase(uri.getHost())) return new Groq(uri,model,key);
        return text -> {
            var body = Map.of("model",model,"response_format",Map.of("type","json_object"),"messages",java.util.List.of(
                    Map.of("role","system","content","Return JSON only: one key id (positive integer), keyword (title), or venue (exact). For private, transactional or unclear requests return {}."),
                    Map.of("role","user","content",text)));
            var response = post(uri,body,key);
            if (response.statusCode()!=200) throw new IllegalStateException();
            String content = JSON.readTree(response.body()).at("/choices/0/message/content").asString();
            return JSON.readValue(content,new tools.jackson.core.type.TypeReference<Map<String,Object>>(){});
        };
    }

    static HttpResponse<String> post(URI uri,Object body,String key) throws Exception {
        var request = HttpRequest.newBuilder(uri).timeout(Duration.ofSeconds(6))
                .header("Content-Type","application/json").POST(HttpRequest.BodyPublishers.ofString(JSON.writeValueAsString(body)));
        if (key!=null) request.header("Authorization","Bearer "+key);
        return HTTP.send(request.build(),HttpResponse.BodyHandlers.ofString());
    }
}
