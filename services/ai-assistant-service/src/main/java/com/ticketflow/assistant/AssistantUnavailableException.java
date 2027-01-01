package com.ticketflow.assistant;

/** Le modèle ne répond pas. La cause va dans les journaux, jamais dans la réponse HTTP. */
public class AssistantUnavailableException extends RuntimeException {
    public AssistantUnavailableException(Throwable cause) {
        super("L'assistant est momentanément indisponible", cause);
    }
}
