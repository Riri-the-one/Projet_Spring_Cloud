package com.ticketflow.assistant;

import com.ticketflow.assistant.security.RateLimiter;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.server.ResponseStatusException;

/** L'identité vient toujours du jeton (« sub »), jamais du corps de la requête. */
@RestController
@RequestMapping("/api/assistant")
class AssistantController {
    record ChatRequest(@NotBlank(message = "Le message est vide") String message) {}
    record ChatReply(String answer) {}
    record RecommendRequest(@NotBlank(message = "Le souhait est vide") String wish) {}

    private final AssistantService assistant;
    private final BookingTools bookings;
    private final ConversationStore memory;
    private final RateLimiter limiter;
    private final int maxLength;

    AssistantController(AssistantService assistant, RateLimiter limiter, BookingTools bookings, ConversationStore memory,
                        @Value("${ticketflow.assistant.max-message-length:500}") int maxLength) {
        this.assistant = assistant;
        this.bookings = bookings;
        this.memory = memory;
        this.limiter = limiter;
        this.maxLength = maxLength;
    }

    @PostMapping("/chat")
    ChatReply chat(@Valid @RequestBody ChatRequest request, @AuthenticationPrincipal Jwt jwt) {
        check(jwt, request.message());
        return new ChatReply(bookings.reply(jwt, request.message())
                .orElseGet(() -> assistant.chat(jwt, request.message())));
    }

    @PostMapping("/recommendations")
    Recommendations recommend(@Valid @RequestBody RecommendRequest request, @AuthenticationPrincipal Jwt jwt) {
        check(jwt, request.wish());
        return assistant.recommend(jwt, request.wish());
    }

    @DeleteMapping("/conversation")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    void forget(@AuthenticationPrincipal Jwt jwt) {
        memory.forget(new ConversationStore.User(jwt.getClaimAsString("iss"), jwt.getSubject()));
    }

    /** Avant l'appel au modèle : un refus ne coûte rien. */
    private void check(Jwt jwt, String text) {
        limiter.check(jwt.getSubject());
        if (text.length() > maxLength) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST,
                    "Message trop long (maximum " + maxLength + " caractères)");
        }
    }
}
