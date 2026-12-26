package com.ticketflow.notificationservice.service;

import com.ticketflow.notificationservice.domain.NotificationCommand;
import java.io.IOException;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import org.springframework.context.event.ContextClosedEvent;
import org.springframework.context.event.EventListener;
import org.springframework.http.MediaType;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import org.springframework.transaction.event.TransactionPhase;
import org.springframework.transaction.event.TransactionalEventListener;
import org.springframework.web.servlet.mvc.method.annotation.SseEmitter;

/**
 * Open SSE connections, grouped by customer (TP9, step 10). They live in the memory of ONE instance:
 * the stream only says "something is new", the history stays in the database behind GET /me.
 */
@Component
public class NotificationStream {

    public record Sent(long customerId, UUID eventId, long bookingId, NotificationCommand.Kind kind) {}
    public record Message(UUID eventId, long bookingId, NotificationCommand.Kind kind) {}

    private final Map<Long, Set<SseEmitter>> emitters = new ConcurrentHashMap<>();

    /** @param lifetimeMillis the stream never outlives the access token that opened it */
    public SseEmitter open(long customerId, long lifetimeMillis) {
        SseEmitter emitter = new SseEmitter(lifetimeMillis);
        emitter.onCompletion(() -> remove(customerId, emitter));
        emitter.onTimeout(emitter::complete);
        emitter.onError(error -> remove(customerId, emitter));
        emitters.compute(customerId, (id, open) -> {
            Set<SseEmitter> all = open == null ? ConcurrentHashMap.newKeySet() : open;
            all.add(emitter);
            return all;
        });
        // Sent at once so that the browser and the gateway know the stream is established.
        send(customerId, emitter, SseEmitter.event().name("connected").data("ok"));
        return emitter;
    }

    /** After the commit only: the browser must find the notification when it reloads the list. */
    @TransactionalEventListener(phase = TransactionPhase.AFTER_COMMIT)
    public void publish(Sent sent) {
        for (SseEmitter emitter : emitters.getOrDefault(sent.customerId(), Set.of())) {
            send(sent.customerId(), emitter, SseEmitter.event().name("notification")
                    .data(new Message(sent.eventId(), sent.bookingId(), sent.kind()), MediaType.APPLICATION_JSON));
        }
    }

    /** Keeps idle connections open and detects the browsers that left. */
    @Scheduled(fixedDelayString = "${ticketflow.notification.stream-heartbeat-ms:20000}")
    public void heartbeat() {
        emitters.forEach((customerId, open) -> open.forEach(emitter ->
                send(customerId, emitter, SseEmitter.event().comment("ping"))));
    }

    /** Otherwise the open streams would hold the graceful shutdown for 30 seconds. */
    @EventListener(ContextClosedEvent.class)
    public void closeAll() {
        emitters.values().forEach(open -> open.forEach(SseEmitter::complete));
    }

    private void send(long customerId, SseEmitter emitter, SseEmitter.SseEventBuilder event) {
        try {
            emitter.send(event);
        } catch (IOException | IllegalStateException gone) {
            remove(customerId, emitter);
        }
    }

    private void remove(long customerId, SseEmitter emitter) {
        emitters.computeIfPresent(customerId, (id, open) -> {
            open.remove(emitter);
            return open.isEmpty() ? null : open;
        });
    }
}
