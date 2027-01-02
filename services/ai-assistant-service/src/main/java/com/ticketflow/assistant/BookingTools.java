package com.ticketflow.assistant;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import java.math.BigDecimal;
import java.time.Duration;
import java.time.Instant;
import java.util.Arrays;
import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.regex.Pattern;
import java.util.stream.Collectors;
import org.slf4j.LoggerFactory;
import org.springframework.ai.chat.model.ToolContext;
import org.springframework.ai.tool.annotation.Tool;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.http.client.SimpleClientHttpRequestFactory;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClient;
import org.springframework.web.server.ResponseStatusException;

@Component
public class BookingTools {
    private static final Pattern MINE = Pattern.compile(
            "(?iu)(?:(?:quelles sont|affiche|liste|montre-moi|donne-moi|je veux voir|voir|historique de) )?mes r[ée]servations?"
            + "|(?:(?:show|list|what are) )?my bookings?");
    private final RestClient booking;

    BookingTools(@Value("${booking.service.url:http://localhost:8083}") String url) {
        var factory = new SimpleClientHttpRequestFactory();
        factory.setConnectTimeout(Duration.ofSeconds(2));
        factory.setReadTimeout(Duration.ofSeconds(4));
        booking = RestClient.builder().baseUrl(url).requestFactory(factory).build();
    }

    @JsonIgnoreProperties(ignoreUnknown = true)
    public record BookingView(long id, long eventId, String eventTitle, int quantity,
                              BigDecimal totalPrice, String status, Instant createdAt) {}

    @Tool(description = "Consulter uniquement les réservations du client connecté.")
    public List<BookingView> myBookings(ToolContext context) {
        Object principal = context == null ? null : context.getContext().get("jwt");
        if (!(principal instanceof Jwt jwt) || jwt.getSubject() == null || jwt.getSubject().isBlank())
            throw new ResponseStatusException(HttpStatus.UNAUTHORIZED);
        // GET /api/bookings renvoie toutes les commandes pour un administrateur, même multirôle.
        if (!(jwt.getClaims().get("realm_access") instanceof Map<?, ?> realm)
                || !(realm.get("roles") instanceof Collection<?> roles)
                || !roles.contains("CUSTOMER") || roles.contains("ADMIN"))
            throw new ResponseStatusException(HttpStatus.FORBIDDEN);
        LoggerFactory.getLogger(BookingTools.class).info("myBookings sub={}", jwt.getSubject());
        try {
            var rows = booking.get().uri("/api/bookings")
                    .headers(headers -> headers.setBearerAuth(jwt.getTokenValue()))
                    .retrieve().body(BookingView[].class);
            if (rows == null) throw new IllegalStateException();
            return Arrays.stream(rows).limit(10).toList();
        } catch (org.springframework.web.client.HttpClientErrorException ex) {
            if (ex.getStatusCode().value() == 401 || ex.getStatusCode().value() == 403)
                throw new ResponseStatusException(ex.getStatusCode());
            throw unavailable();
        } catch (RuntimeException ex) {
            throw unavailable();
        }
    }

    private AssistantUnavailableException unavailable() {
        return new AssistantUnavailableException(new IllegalStateException("Booking unavailable"));
    }

    // Routage déterministe avant le modèle : aucune réponse privée dans le prompt ou la mémoire.
    Optional<String> reply(Jwt jwt, String message) {
        String query = message.strip().replaceAll("[?!. ]+$", "").replaceAll("\\s+", " ");
        if (!MINE.matcher(query).matches()) return Optional.empty();
        boolean english = query.toLowerCase(java.util.Locale.ROOT).contains("my booking");
        var rows = myBookings(new ToolContext(Map.of("jwt", jwt)));
        if (rows.isEmpty()) return Optional.of(english ? "No bookings." : "Aucune réservation.");
        return Optional.of(rows.stream().map(row -> "#%d · %s · %d %s · %s · %s · %s".formatted(
                row.id(), row.eventTitle(), row.quantity(), english ? "seat(s)" : "place(s)",
                row.totalPrice(), row.status(), row.createdAt())).collect(Collectors.joining("\n")));
    }
}
