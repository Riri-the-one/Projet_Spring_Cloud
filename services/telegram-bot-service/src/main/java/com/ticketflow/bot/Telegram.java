package com.ticketflow.bot;

import jakarta.annotation.PreDestroy;
import jakarta.servlet.http.HttpServletRequest;
import java.net.URI;
import java.time.Instant;
import java.util.*;
import java.util.concurrent.*;
import org.springframework.core.env.Environment;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;
import tools.jackson.databind.JsonNode;

@RestController
class Telegram {
    interface Output {
        long send(long chat,String text,Keyboards.Keyboard keyboard) throws Exception;
        default void send(long chat,String text) throws Exception { send(chat,text,null); }
        default void acknowledge(String query,String error) throws Exception {}
    }
    final Keyboards keyboards = new Keyboards();
    private final Assistant assistant;
    final String secret;
    final Output output;
    record Captured(long update, String text, String source,Keyboards.Keyboard keyboard) {}
    final BlockingQueue<Captured> replies = new ArrayBlockingQueue<>(64);
    final ThreadPoolExecutor workers = new ThreadPoolExecutor(2,2,0,TimeUnit.SECONDS,new ArrayBlockingQueue<>(32));
    private final Map<Long,Long> seen = new LinkedHashMap<>();
    private long second;
    private int count;

    Telegram(Environment env, Assistant assistant) {
        this.assistant = assistant;
        secret = Bot.required(env,"TELEGRAM_WEBHOOK_SECRET");
        output = switch (env.getProperty("TELEGRAM_MODE","mock")) {
            case "mock" -> env.matchesProfiles("zainab-demo") ? null : (chat,text,keyboard) -> 0;
            case "live" -> live(URI.create("https://api.telegram.org/bot"+Bot.required(env,"TELEGRAM_BOT_TOKEN")+"/sendMessage"));
            default -> throw new IllegalArgumentException("TELEGRAM_MODE");
        };
    }

    static Output live(URI endpoint) {
        return new Output() {
            public void acknowledge(String query,String error) throws Exception {
                var body = new HashMap<String,Object>();
                body.put("callback_query_id", query);
                if (error!=null) body.put("text", error);
                var response=Bot.post(endpoint.resolve("answerCallbackQuery"),body,null);
                if (response.statusCode()!=200 || !Bot.JSON.readTree(response.body()).path("ok").asBoolean())
                    throw new IllegalStateException("Telegram unavailable");
            }

            public long send(long chat,String text,Keyboards.Keyboard keyboard) throws Exception {
                var body = new HashMap<String,Object>(Map.of("chat_id",chat,"text",text));
                if (keyboard!=null && !keyboard.rows().isEmpty())
                    body.put("reply_markup",Map.of("inline_keyboard",keyboard.rows()));
                return deliver(endpoint,body);
            }
        };
    }

    private static long deliver(URI endpoint,Map<String,Object> body) throws Exception {
        for (int attempt=0; attempt<2; attempt++) {
            var response = Bot.post(endpoint,body,null);
            int status = response.statusCode();
            if (status==200 && Bot.JSON.readTree(response.body()).path("ok").asBoolean())
                return Bot.JSON.readTree(response.body()).at("/result/message_id").asLong(0);
            if (attempt==1 || status!=429 && status<500) break;
            int delay = status==429 ? Bot.JSON.readTree(response.body()).at("/parameters/retry_after").asInt(2) : 1;
            if (delay>15) break;
            Thread.sleep(1000L*Math.max(1,delay));
        }
        throw new IllegalStateException("Telegram unavailable");
    }

    @PreDestroy void stop() { workers.shutdownNow(); }

    @PostMapping("/webhooks/telegram")
    ResponseEntity<Void> receive(HttpServletRequest request) throws Exception {
        if (!secret.equals(request.getHeader("X-Telegram-Bot-Api-Secret-Token"))) return status(403);
        byte[] bytes = request.getInputStream().readNBytes(32769);
        if (bytes.length>32768) return status(413);
        JsonNode update;
        try { update = Bot.JSON.readTree(bytes); }
        catch (RuntimeException ex) { return status(400); }
        boolean callback=update.has("callback_query");
        if (callback && update.has("message")) return status(400);
        var query=update.path("callback_query");
        var message = callback?query.path("message"):update.path("message");
        var id = update.path("update_id");
        var chat = message.at("/chat/id");
        var date = message.path("date");
        if (!id.isIntegralNumber() || !id.canConvertToLong() || id.asLong()<0) return status(400);
        if (!callback && !update.has("message")) return status(200);
        var from=(callback?query:message).path("from");
        var sender=from.path("id");
        if (!telegramId(chat) || !date.isIntegralNumber() || !date.canConvertToLong()) return status(400);
        if ((callback || !sender.isMissingNode()) && (!telegramId(sender) || sender.asLong()<1)) return status(400);
        String callbackId=query.path("id").asString("");
        var messageId=message.path("message_id");
        if (callback && (!query.path("id").isString() || !callbackId.matches("[a-zA-Z0-9_-]{1,128}")
                || !messageId.isIntegralNumber() || !messageId.canConvertToLong() || messageId.asLong()<1)) return status(400);
        long now = Instant.now().getEpochSecond();
        boolean stale=date.asLong()<now-300 || date.asLong()>now+30;
        if (stale && !callback) return status(200);
        String text = message.path("text").isString() ? message.get("text").asString() : "";
        long destination = chat.asLong();
        long user=sender.asLong(0);
        boolean en=from.path("language_code").asString("").startsWith("en");
        String trace = UUID.randomUUID().toString();
        synchronized (seen) {
            seen.values().removeIf(expiry -> expiry<=now);
            if (seen.containsKey(id.asLong())) return status(200);
            if (second!=now) { second=now; count=0; }
            if (++count>15 || seen.size()>=10000) return status(429);
            try {
                workers.execute(() -> {
                    try {
                        Assistant.Reply reply;
                        if (callback) {
                            var action=stale?null:keyboards.take(query.path("data").asString(""),destination,user,
                                    messageId.asLong(),Instant.now().getEpochSecond());
                            String error=en?"Invalid or expired button. Try /start.":"Bouton invalide ou expiré. Relancez /start.";
                            if (output!=null) output.acknowledge(callbackId,action==null?error:null);
                            if (action==null) {
                                if (output==null) replies.offer(new Captured(id.asLong(),error,"mock",null));
                                return;
                            }
                            reply=assistant.click(action);
                        } else reply=assistant.reply(text,en);
                        String body = reply.text().substring(0,Math.min(reply.text().length(),4000));
                        var keyboard=keyboards.create(user>0?reply.actions():List.of());
                        long sent=output==null?id.asLong():output.send(destination,body,keyboard);
                        keyboards.register(keyboard,destination,user,sent,Instant.now().getEpochSecond(),reply.actions());
                        if (output==null) replies.offer(new Captured(id.asLong(),body,reply.source(),keyboard));
                    } catch (Exception ex) {
                        System.getLogger("telegram").log(System.Logger.Level.WARNING,"Delivery failed "+trace);
                    }
                });
                seen.put(id.asLong(),now+600);
            } catch (RejectedExecutionException full) { return status(503); }
        }
        return ResponseEntity.ok().header("X-Correlation-Id",trace).build();
    }

    private static boolean telegramId(JsonNode value) {
        return value.isIntegralNumber() && value.canConvertToLong() && value.asLong()!=0
                && value.asLong()>-(1L<<52) && value.asLong()<(1L<<52);
    }

    private ResponseEntity<Void> status(int code) { return ResponseEntity.status(code).build(); }
}

@RestController
@org.springframework.context.annotation.Profile("zainab-demo")
@org.springframework.boot.autoconfigure.condition.ConditionalOnProperty(name="TELEGRAM_MODE",havingValue="mock",matchIfMissing=true)
class Capture {
    private final Telegram telegram;
    Capture(Telegram telegram) { this.telegram=telegram; }

    @GetMapping("/capture")
    ResponseEntity<String> poll(@RequestHeader("X-Telegram-Bot-Api-Secret-Token") String secret,
                                @RequestParam(required=false) Long update) {
        if (!telegram.secret.equals(secret)) return ResponseEntity.status(403).build();
        var result=telegram.replies.stream().filter(r -> update==null || r.update()==update).findFirst();
        if (result.isEmpty() || !telegram.replies.remove(result.get())) return ResponseEntity.ok().build();
        return ResponseEntity.ok().header("X-AI-Source",result.get().source()).contentType(org.springframework.http.MediaType.parseMediaType("text/plain;charset=UTF-8"))
                .body(result.get().text());
    }
}
