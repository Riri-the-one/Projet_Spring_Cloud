package com.ticketflow.bot;

import com.sun.net.httpserver.HttpServer;
import java.net.*;
import java.time.Instant;
import java.util.*;
import java.util.concurrent.*;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.Test;
import org.springframework.mock.env.MockEnvironment;
import org.springframework.mock.web.MockHttpServletRequest;
import static org.junit.jupiter.api.Assertions.*;

class BotTest {
    @Test void credentialsAndInventedIdsNeverReachTools() {
        Assistant.Reader forbidden = (tool,args)->{throw new AssertionError();};
        var local = new Assistant(t->{throw new AssertionError();}, forbidden);
        for (String text : List.of("Cherche gsk_"+"x".repeat(32), "Bearer example", "eyJabc.def.ghi"))
            assertTrue(local.answer(text).contains("transactions"));
        var invented = new Assistant(t->Map.of("id",12), forbidden);
        for (String text : List.of("Concerts à Rabat", "Event 123", "Concert à moins de 12 euros"))
            assertTrue(invented.answer(text).contains("/event"));
    }

    @Test void policyAndFallback() {
        Assistant.Reader forbidden = (tool,args)->{throw new AssertionError();};
        var bot = new Assistant(t->{throw new AssertionError();},forbidden);
        for (String text : List.of("Réserve deux places","Paie","Annule ma réservation","Montre mes billets","Book tickets"))
            assertTrue(bot.answer(text).contains("transactions"));
        assertTrue(new Assistant(t->Map.of("tool","pay"),forbidden).answer("concert").contains("/event"));
        var fallback = new Assistant(t->{throw new Exception();},(tool,args)->"[]");
        assertTrue(fallback.answer("Find jazz").contains("No results"));
        assertTrue(fallback.answer("Cherche jazz").contains("Aucun"));
        assertTrue(new Assistant(Assistant::mock,(tool,args)->{throw new Exception();}).answer("/event 12").contains("indisponible"));
    }

    @Test void sendMessageUsesOnlyChatAndPlainText() throws Exception {
        var server=HttpServer.create(new InetSocketAddress("127.0.0.1",0),0);
        var received=new CompletableFuture<String>();
        server.createContext("/sendMessage",exchange->{
            try (exchange) {
                received.complete(new String(exchange.getRequestBody().readAllBytes(),java.nio.charset.StandardCharsets.UTF_8));
                byte[] body="{\"ok\":true}".getBytes();
                exchange.sendResponseHeaders(200,body.length);
                exchange.getResponseBody().write(body);
            }
        });
        server.start();
        try {
            Telegram.live(URI.create("http://127.0.0.1:"+server.getAddress().getPort()+"/sendMessage"))
                    .send(42,"Événement <Atlas>");
            var payload=Bot.JSON.readTree(received.get(2,TimeUnit.SECONDS));
            assertEquals(2,payload.size());
            assertEquals(42,payload.get("chat_id").asLong());
            assertEquals("Événement <Atlas>",payload.get("text").asString());
        } finally { server.stop(0); }
    }

    @Test void localCloudAndTelegram() throws Exception {
        var server = HttpServer.create(new InetSocketAddress("127.0.0.1",0),0);
        AtomicInteger calls = new AtomicInteger();
        server.createContext("/chat/completions",exchange->{
            try (exchange) {
                String request = new String(exchange.getRequestBody().readAllBytes());
                String result = request.contains("jazz") && "Bearer test".equals(exchange.getRequestHeaders().getFirst("Authorization"))
                        ? "{\"keyword\":\"jazz\"}" : "bad";
                byte[] body = Bot.JSON.writeValueAsBytes(Map.of("choices",List.of(Map.of("message",Map.of("content",result)))));
                exchange.sendResponseHeaders(200,body.length);
                exchange.getResponseBody().write(body);
            }
        });
        server.createContext("/sendMessage",exchange->{
            try (exchange) { calls.incrementAndGet(); exchange.sendResponseHeaders(503,-1); }
        });
        server.start();
        try {
            String url="http://127.0.0.1:"+server.getAddress().getPort();
            var model=Bot.cloud(url,"model","test");
            assertEquals(Map.of("keyword","jazz"),model.decide("find jazz"));
            assertThrows(Exception.class,()->model.decide("bad"));
            assertThrows(Exception.class,()->Telegram.live(URI.create(url+"/sendMessage")).send(1,"test"));
            assertEquals(2,calls.get());
        } finally { server.stop(0); }
    }

    MockHttpServletRequest update(long id,long date,String text) {
        var request = new MockHttpServletRequest();
        request.addHeader("X-Telegram-Bot-Api-Secret-Token","test");
        request.setContent(Bot.JSON.writeValueAsBytes(Map.of("update_id",id,"message",Map.of(
                "date",date,"chat",Map.of("id",1),"text",text))));
        return request;
    }

    @Test void webhook() throws Exception {
        var env = new MockEnvironment().withProperty("TELEGRAM_WEBHOOK_SECRET","test");
        env.setActiveProfiles("zainab-demo");
        var telegram = new Telegram(env,new Assistant(Assistant::mock,(tool,args)->"[]"));
        long now=Instant.now().getEpochSecond();
        try (var pool=Executors.newVirtualThreadPerTaskExecutor()) {
            assertEquals(403,telegram.receive(new MockHttpServletRequest()).getStatusCode().value());
            assertEquals(200,telegram.receive(update(1,now-301,"old")).getStatusCode().value());
            var large = update(2,now,"x".repeat(33000));
            assertEquals(413,telegram.receive(large).getStatusCode().value());
            Callable<Integer> send=()->telegram.receive(update(3,now,"/event 12")).getStatusCode().value();
            for (var future:pool.invokeAll(List.of(send,send))) assertEquals(200,future.get());
            send.call();
            telegram.receive(update(4,now,"x".repeat(401)));
            var photo=update(5,now,"");
            photo.setContent(("{\"update_id\":5,\"message\":{\"chat\":{\"id\":1},\"date\":"+now+",\"photo\":[]}}").getBytes());
            telegram.receive(photo);
            telegram.workers.shutdown();
            assertTrue(telegram.workers.awaitTermination(3,TimeUnit.SECONDS));
            assertEquals(3,telegram.replies.size());
            assertEquals(1,telegram.replies.stream().filter(s->s.text().contains("introuvable")).count());
        } finally { telegram.stop(); }
    }
}
