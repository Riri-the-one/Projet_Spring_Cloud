package com.ticketflow.assistant.security;

import java.time.Clock;
import java.time.Instant;
import java.util.ArrayDeque;
import java.util.Deque;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

/**
 * Au plus N questions par minute et par utilisateur : chaque question coûte du temps de calcul ou de l'argent.
 * Limite connue : le compteur est en mémoire, donc propre à chaque instance du service.
 */
@Component
public class RateLimiter {
    private static final int WINDOW_SECONDS = 60;

    private final Map<String, Deque<Instant>> hits = new ConcurrentHashMap<>();
    private final int max;
    private final Clock clock;

    RateLimiter(@Value("${ticketflow.assistant.requests-per-minute:10}") int max, Clock clock) {
        this.max = max;
        this.clock = clock;
    }

    /** Lève TooManyRequestsException (HTTP 429) quand l'utilisateur dépasse sa limite. */
    public void check(String user) {
        Instant now = clock.instant();
        Instant windowStart = now.minusSeconds(WINDOW_SECONDS);
        Deque<Instant> recent = hits.computeIfAbsent(user, key -> new ArrayDeque<>());
        synchronized (recent) {
            while (!recent.isEmpty() && !recent.peekFirst().isAfter(windowStart)) {
                recent.pollFirst();
            }
            if (recent.size() >= max) {
                throw new TooManyRequestsException();
            }
            recent.addLast(now);
        }
    }
}
