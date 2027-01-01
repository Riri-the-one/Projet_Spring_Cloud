package com.ticketflow.assistant;

import java.util.List;

/** Forme de la réponse « recommandations » (TP10, étape 4). */
public record Recommendations(List<Pick> picks) {
    /** Un événement conseillé, avec la raison en une phrase. */
    public record Pick(Long eventId, String title, String reason) {}
}
