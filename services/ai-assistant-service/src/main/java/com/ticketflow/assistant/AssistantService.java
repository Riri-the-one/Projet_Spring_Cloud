package com.ticketflow.assistant;

import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.stereotype.Service;

/**
 * PROVISOIRE : fixe les trois méthodes dont l'API a besoin. Tant que le modèle n'est pas branché,
 * chaque appel répond 503 au lieu d'inventer une réponse.
 * À remplacer par la version du TP10 : étapes 2 à 4 (Zainab), 5 (Salma, Manar) et 7 (Salma).
 */
@Service
public class AssistantService {
    public String chat(Jwt jwt, String message) {
        throw notReady();
    }

    public Recommendations recommend(Jwt jwt, String wish) {
        throw notReady();
    }

    /** Efface la mémoire de cet utilisateur, et seulement la sienne. */
    public void forget(Jwt jwt) {
        throw notReady();
    }

    private static AssistantUnavailableException notReady() {
        return new AssistantUnavailableException(new IllegalStateException("AssistantService is not implemented yet"));
    }
}
