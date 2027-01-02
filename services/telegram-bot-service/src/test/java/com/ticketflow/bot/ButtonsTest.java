package com.ticketflow.bot;

import static org.junit.jupiter.api.Assertions.*;

import com.sun.net.httpserver.HttpServer;
import java.net.InetSocketAddress;
import java.net.URI;
import java.time.Instant;
import java.util.*;
import java.util.concurrent.*;
import org.junit.jupiter.api.Test;
import org.springframework.mock.env.MockEnvironment;
import org.springframework.mock.web.MockHttpServletRequest;

class ButtonsTest {
    private static final String ROW = """
            {"id":12,"title":"Atlas","venue":"Rabat","price":125,"startsAt":"2030-05-20T19:00:00Z"}
            """;

    @Test void pagingAndBackUseOnlyPublicTools() {
        var calls = new ArrayList<Map<String,Object>>();
        var bot = new Assistant(Assistant::mock,(tool,args) -> {
            calls.add(args);
            assertEquals(args.containsKey("id")?"get_public_event":"search_public_events",tool);
            return "["+String.join(",", Collections.nCopies(args.containsKey("id")?1:5,ROW))+"]";
        });
        var welcome = bot.reply("/start",true);
        assertTrue(welcome.text().contains("Welcome"));
        var first = bot.click(welcome.actions().getFirst());
        var second = bot.click(first.actions().getLast());
        var detail = bot.click(second.actions().get(1));
        assertTrue(detail.text().contains("UTC"));
        assertEquals("Back",detail.actions().getFirst().label());
        var back = bot.click(detail.actions().getFirst());
        assertEquals(second.text(),back.text());
        assertEquals(List.of(Map.of(),Map.of("page",1,"size",5),Map.of("id",12L),Map.of("page",1,"size",5)),calls);
        var last = bot.click(new Assistant.Action("last",welcome.actions().getFirst().intent(),19,null));
        assertFalse(last.actions().stream().anyMatch(a -> a.label().equals("Next")));
    }

    @Test void expiresAndRejectsWrongContextAndReplay() {
        var keys = new Keyboards();
        var choices = new Assistant(Assistant::mock,null).reply("/help").actions();
        var keyboard = keys.create(choices);
        String data = keyboard.rows().getFirst().getFirst().get("callback_data");
        assertTrue(data.length()<=64);
        keys.register(keyboard,42,9,6,0,choices);
        assertNull(keys.take(data,41,9,6,1));
        assertNull(keys.take(data,42,8,6,1));
        assertNull(keys.take(data,42,9,7,1));
        assertNull(keys.take(data+"0",42,9,6,1));
        assertNull(keys.take(keyboard.nonce()+":6",42,9,6,1));
        assertNull(keys.take(data,42,9,6,300));
        keys.register(keyboard,42,9,6,301,choices);
        assertEquals(choices.getFirst(),keys.take(data,42,9,6,302));
        assertNull(keys.take(data,42,9,6,303));
    }

    private static MockHttpServletRequest request(Object body) {
        var req = new MockHttpServletRequest();
        req.addHeader("X-Telegram-Bot-Api-Secret-Token","test");
        req.setContent(Bot.JSON.writeValueAsBytes(body));
        return req;
    }

    @Test void callbackThroughWebhook() throws Exception {
        var env = new MockEnvironment().withProperty("TELEGRAM_WEBHOOK_SECRET","test");
        env.setActiveProfiles("zainab-demo");
        var calls=new ConcurrentLinkedQueue<String>();
        var bot = new Telegram(env,new Assistant(Assistant::mock,(tool,args)->{
            calls.add(tool);
            return "["+ROW+"]";
        }));
        var message=Map.of("chat",Map.of("id",1),"date",Instant.now().getEpochSecond(),
                "message_id",10,"from",Map.of("id",7),"text","/start");
        try {
            assertEquals(200,bot.receive(request(Map.of("update_id",10,"message",message))).getStatusCode().value());
            var welcome=bot.replies.poll(3,TimeUnit.SECONDS);
            String data=welcome.keyboard().rows().get(1).getFirst().get("callback_data");
            var query=Map.of("id","123","message",message,"from",Map.of("id",7),"data",data);
            for (int id:List.of(11,11,12)) {
                assertEquals(200,bot.receive(request(Map.of("update_id",id,"callback_query",query))).getStatusCode().value());
            }
            bot.workers.shutdown();
            assertTrue(bot.workers.awaitTermination(4,TimeUnit.SECONDS));
            assertEquals(List.of("search_public_events"),List.copyOf(calls));
            assertEquals(2,bot.replies.size());
            assertTrue(bot.replies.stream().anyMatch(r->r.text().contains("expiré")));
            assertTrue(bot.replies.stream().anyMatch(r->r.text().contains("Atlas")));
        } finally { bot.stop(); }
    }

    @Test void inlineMarkupAndAcknowledgementUseLocalHttp() throws Exception {
        var server=HttpServer.create(new InetSocketAddress("127.0.0.1",0),0);
        var received=new ConcurrentHashMap<String,tools.jackson.databind.JsonNode>();
        server.createContext("/", exchange -> {
            try (exchange) {
                received.put(exchange.getRequestURI().getPath(),Bot.JSON.readTree(exchange.getRequestBody().readAllBytes()));
                byte[] body="{\"ok\":true,\"result\":{\"message_id\":42}}".getBytes();
                exchange.sendResponseHeaders(200,body.length);
                exchange.getResponseBody().write(body);
            }
        });
        server.start();
        try {
            var out=Telegram.live(URI.create("http://127.0.0.1:"+server.getAddress().getPort()+"/sendMessage"));
            var menu=new Assistant(Assistant::mock,null).reply("/help");
            assertEquals(42,out.send(8,menu.text(),new Keyboards().create(menu.actions())));
            out.acknowledge("123",null);
            assertTrue(received.get("/sendMessage").at("/reply_markup/inline_keyboard/0/0/callback_data").isString());
            assertEquals("123",received.get("/answerCallbackQuery").path("callback_query_id").asString());
        } finally { server.stop(0); }
    }
}
