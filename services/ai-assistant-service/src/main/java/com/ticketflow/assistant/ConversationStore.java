package com.ticketflow.assistant;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayDeque;
import java.util.LinkedHashMap;
import java.util.List;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

/** Port pour la mémoire de Salma. Ne conserver que les références publiques, jamais le texte ni le JWT. */
interface ConversationStore {
    record User(String issuer, String subject) {}
    record Snapshot(List<List<Long>> turns) {}
    Snapshot read(User user);
    void append(User user, Snapshot before, List<Long> ids);
    void forget(User user);
}

@Component
class VolatileConversations implements ConversationStore {
    private record Entry(Snapshot snapshot, Instant expires) {}
    private final LinkedHashMap<User, Entry> recent = new LinkedHashMap<>();
    private final Clock clock;
    private final int turns;

    VolatileConversations(Clock clock, @Value("${ticketflow.assistant.memory-messages:10}") int messages) {
        this.clock = clock;
        this.turns = Math.max(1, messages / 2);
    }

    public synchronized Snapshot read(User user) {
        Instant now = clock.instant();
        recent.values().removeIf(e -> !now.isBefore(e.expires()));
        if (!recent.containsKey(user) && recent.size() >= 1000) recent.pollFirstEntry();
        return recent.computeIfAbsent(user, key -> entry(List.of())).snapshot();
    }

    public synchronized void append(User user, Snapshot before, List<Long> ids) {
        var current = recent.get(user);
        // Un DELETE ou une éviction pendant l'inférence ne doit pas ressusciter l'ancien contexte.
        if (current == null || current.snapshot() != before || !clock.instant().isBefore(current.expires())) return;
        var history = new ArrayDeque<>(before.turns());
        if (history.size() >= turns) history.removeFirst();
        history.addLast(List.copyOf(ids));
        recent.putLast(user, entry(List.copyOf(history)));
    }

    private Entry entry(List<List<Long>> history) {
        return new Entry(new Snapshot(history), clock.instant().plus(Duration.ofMinutes(20)));
    }

    public synchronized void forget(User user) { recent.remove(user); }
}
