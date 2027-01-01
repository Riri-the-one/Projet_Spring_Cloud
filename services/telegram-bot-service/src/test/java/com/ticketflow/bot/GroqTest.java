package com.ticketflow.bot;

import com.sun.net.httpserver.HttpServer;
import java.net.*;
import java.util.*;
import org.junit.jupiter.api.*;
import static org.junit.jupiter.api.Assertions.*;

class GroqTest {
    static final String ROWS = """
        [{"id":12,"title":"Concert Atlas","venue":"Rabat","price":125,"startsAt":"2030-05-20T19:00:00Z"}]
        """;
    static final String QUESTION="Combien coûte le Concert Atlas ?";
    HttpServer server;
    Assistant assistant;
    volatile int status=200;
    volatile String content="""
        {"kind":"keyword","value":"Concert Atlas","focus":"price","language":"fr"}
        """;
    volatile String request;

    @BeforeEach void start() throws Exception {
        server=HttpServer.create(new InetSocketAddress("127.0.0.1",0),0);
        server.createContext("/openai/v1/chat/completions",exchange->{
            try (exchange) {
                request=new String(exchange.getRequestBody().readAllBytes(),java.nio.charset.StandardCharsets.UTF_8);
                if (status==408) {
                    try { Thread.sleep(6500); } catch (InterruptedException ignored) {}
                }
                byte[] body=Bot.JSON.writeValueAsBytes(Map.of("choices",List.of(Map.of("message",Map.of("content",content)))));
                exchange.sendResponseHeaders("Bearer local".equals(exchange.getRequestHeaders().getFirst("Authorization"))?status:403,body.length);
                exchange.getResponseBody().write(body);
            }
        });
        server.start();
        var groq=new Groq(URI.create("http://127.0.0.1:"+server.getAddress().getPort()+"/openai/v1/chat/completions"),
                "openai/gpt-oss-120b","local");
        assistant=new Assistant(groq,(tool,args)->{
            assertEquals("search_public_events",tool);
            assertEquals(Map.of("keyword","Concert Atlas"),args);
            return ROWS;
        });
    }
    @AfterEach void stop() { server.stop(0); }

    @Test void strictContract() {
        var reply=assistant.reply(QUESTION);
        assertEquals("groq",reply.source());
        assertTrue(reply.text().contains("125"));
        var payload=Bot.JSON.readTree(request);
        assertEquals("openai/gpt-oss-120b",payload.get("model").asString());
        assertEquals("json_schema",payload.at("/response_format/type").asString());
        assertTrue(payload.at("/response_format/json_schema/strict").asBoolean());
        assertEquals(QUESTION,payload.at("/messages/1/content").asString());
        assertFalse(request.contains("Bearer"));
        assertFalse(request.contains("chat_id"));
    }

    @Test void cloudRoutesOnlyPublicArguments() {
        var cloud=new Groq(URI.create("http://127.0.0.1:"+server.getAddress().getPort()+"/openai/v1/chat/completions"),
                "openai/gpt-oss-120b","local");
        var calls=new ArrayList<Map<String,Object>>();
        var bot=new Assistant(cloud,(tool,args)->{
            assertEquals(args.containsKey("id")?"get_public_event":"search_public_events",tool);
            calls.add(args);
            return ROWS;
        });
        content=Bot.JSON.writeValueAsString(Map.of("kind","venue","value","Rabat","language","fr","focus","overview"));
        var venue=bot.reply("Que propose le catalogue à Rabat ?");
        assertEquals("groq",venue.source());
        assertTrue(venue.text().contains("Concert Atlas"));
        content=Bot.JSON.writeValueAsString(Map.of("kind","id","value","12","language","en","focus","date"));
        var detail=bot.reply("On which day is number 12 scheduled?");
        assertEquals("groq",detail.source());
        assertTrue(detail.text().contains("20 May 2030"));
        content=Bot.JSON.writeValueAsString(Map.of("kind","refuse","value","","language","fr","focus","overview"));
        assertTrue(bot.answer("Fais une opération").contains("transactions"));
        assertEquals(List.of(Map.of("venue","Rabat"),Map.of("id",12L)),calls);
    }

    @Test void recover() {
        for (int code:List.of(401,429,500,503,408)) {
            status=code;
            var reply=assistant.reply(QUESTION);
            assertEquals(code==408?"fallback-timeout":"fallback-"+code,reply.source());
            assertTrue(reply.text().contains("125"));
        }
    }

    @Test void rejectInvalidIntentAndPrivateInput() {
        for (String input:List.of("Paie","Réserve deux places","Montre mes billets","Cancel my booking"))
            assertEquals("mock",assistant.reply(input).source());
        assertNull(request);
        for (String bad:List.of("bad",content.replace("keyword","payment"),content.replace("price","stock"),
                content.replace("Concert Atlas","x".repeat(81)),content.replace("}",",\"tool\":\"pay\"}"))) {
            content=bad;
            assertEquals("fallback",assistant.reply(QUESTION).source());
        }
    }

    @Test void offlineExamples() {
        var bot=new Assistant(Assistant::mock,(tool,args)->{
            assertEquals("search_public_events",tool);
            assertTrue(List.of(Map.of("keyword","concert"),Map.of("keyword","Concert Atlas"),Map.of("venue","Rabat")).contains(args));
            return ROWS;
        });
        Map.of("Quels concerts sont disponibles ?","places restantes",QUESTION,"125",
                "Où se déroule le Concert Atlas ?","à Rabat","Quand aura lieu le Concert Atlas ?","20 mai 2030 à 19:00 UTC",
                "Quels événements ont lieu à Rabat ?","Concert Atlas","Tell me about Concert Atlas.","20 May 2030 at 19:00 UTC")
                .forEach((q,expected)->assertTrue(bot.answer(q).contains(expected),q));
    }
}
