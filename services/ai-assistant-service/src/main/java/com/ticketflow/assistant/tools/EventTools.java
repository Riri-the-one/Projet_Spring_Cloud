package com.ticketflow.assistant.tools;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import java.math.BigDecimal;
import java.net.URI;
import java.net.http.HttpClient;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Set;
import org.springframework.ai.chat.model.ToolContext;
import org.springframework.ai.tool.annotation.Tool;
import org.springframework.ai.tool.annotation.ToolParam;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.core.ParameterizedTypeReference;
import org.springframework.http.HttpStatus;
import org.springframework.http.client.JdkClientHttpRequestFactory;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientResponseException;
import org.springframework.web.util.UriComponentsBuilder;

/** Read-only Spring AI tools. The model cannot choose a URL, HTTP method or user identity. */
@Component
public class EventTools {
    public static final String ACCESS_TOKEN = "accessToken";
    private static final Set<String> CATEGORIES = Set.of("CONCERT", "CONFERENCE", "FESTIVAL", "SPECTACLE", "SPORT", "AUTRE");
    private final URI gateway;
    private final RestClient http;

    public EventTools(@Value("${ticketflow.assistant.gateway-url:http://localhost:8080}") String gatewayUrl) {
        gateway = URI.create(gatewayUrl);
        if (!Set.of("http", "https").contains(gateway.getScheme()) || gateway.getHost() == null
                || gateway.getUserInfo() != null || gateway.getQuery() != null || gateway.getFragment() != null) {
            throw new IllegalArgumentException("Invalid assistant gateway URL");
        }
        var factory = new JdkClientHttpRequestFactory(HttpClient.newBuilder()
                .connectTimeout(Duration.ofSeconds(2)).followRedirects(HttpClient.Redirect.NEVER).build());
        factory.setReadTimeout(Duration.ofSeconds(4));
        http = RestClient.builder().requestFactory(factory).build();
    }

    @Tool(name = "search_events", description = "Search published TicketFlow events with optional combined filters. Returns actual current availability and prices, at most 10 results.")
    public Result searchEvents(
            @ToolParam(required = false, description = "Part of the event title") String keyword,
            @ToolParam(required = false, description = "Exact venue/city") String venue,
            @ToolParam(required = false, description = "Inclusive ISO-8601 instant, e.g. 2027-02-01T00:00:00Z") String from,
            @ToolParam(required = false, description = "Exclusive ISO-8601 instant") String to,
            @ToolParam(required = false, description = "Minimum price") BigDecimal minPrice,
            @ToolParam(required = false, description = "Maximum price") BigDecimal maxPrice,
            @ToolParam(required = false, description = "CONCERT, CONFERENCE, FESTIVAL, SPECTACLE, SPORT or AUTRE") String categorie,
            @ToolParam(required = false, description = "Zero-based page number") Integer page,
            ToolContext context) {
        try {
            if (tooLong(keyword) || tooLong(venue)
                    || (categorie != null && !CATEGORIES.contains(categorie))
                    || (page != null && (page < 0 || page > 1000))
                    || (minPrice != null && minPrice.signum() < 0)
                    || (maxPrice != null && maxPrice.signum() < 0)
                    || (minPrice != null && maxPrice != null && minPrice.compareTo(maxPrice) > 0))
                return Result.error("Filtres invalides");
            Instant start = from == null ? null : Instant.parse(from);
            Instant end = to == null ? null : Instant.parse(to);
            if (start != null && end != null && !start.isBefore(end)) return Result.error("Dates invalides");

            // Treat values as URI variables, so a title containing & or ? cannot inject parameters.
            var uri = UriComponentsBuilder.fromUri(gateway).path("/api/events")
                    .queryParam("page", page == null ? 0 : page).queryParam("size", 10);
            var values = new java.util.HashMap<String, Object>();
            add(uri, values, "keyword", keyword);
            add(uri, values, "venue", venue);
            add(uri, values, "from", start);
            add(uri, values, "to", end);
            add(uri, values, "minPrice", minPrice);
            add(uri, values, "maxPrice", maxPrice);
            add(uri, values, "categorie", categorie);
            List<EventData> events = http.get().uri(uri.encode().buildAndExpand(values).toUri())
                    .headers(headers -> headers.setBearerAuth(token(context)))
                    .retrieve().body(new ParameterizedTypeReference<List<EventData>>() {});
            if (events == null || events.stream().anyMatch(event -> !valid(event)))
                return Result.error("Données événement indisponibles");
            return new Result("OK", events.stream().limit(10).map(EventData::safe).toList());
        } catch (java.time.DateTimeException | IllegalArgumentException ex) {
            return Result.error("Filtres ou contexte invalides");
        } catch (Exception ex) {
            return Result.error("Catalogue indisponible");
        }
    }

    @Tool(name = "get_event", description = "Read the real details of one published event, using its numeric ID.")
    public Result getEvent(long eventId, ToolContext context) {
        if (eventId < 1) return Result.error("Identifiant invalide");
        try {
            URI uri = UriComponentsBuilder.fromUri(gateway).path("/api/events/{id}").buildAndExpand(eventId).toUri();
            EventData event = http.get().uri(uri)
                    .headers(headers -> headers.setBearerAuth(token(context)))
                    .retrieve().body(EventData.class);
            if (!valid(event) || event.id() != eventId) return Result.error("Données événement indisponibles");
            return new Result("OK", List.of(event.safe()));
        } catch (RestClientResponseException ex) {
            return Result.error(ex.getStatusCode().equals(HttpStatus.NOT_FOUND) ? "Événement introuvable" : "Catalogue indisponible");
        } catch (Exception ex) {
            return Result.error("Catalogue indisponible");
        }
    }

    @Tool(name = "get_remaining_seats", description = "Check the number of remaining seats of a published event in real time. Zero means sold out. This tool never reserves seats.")
    public Result getRemainingSeats(long eventId, ToolContext context) {
        return getEvent(eventId, context);
    }

    private static boolean tooLong(String s) { return s != null && s.length() > 100; }

    private static String token(ToolContext context) {
        if (context == null || !(context.getContext().get(ACCESS_TOKEN) instanceof String token) || token.isBlank())
            throw new IllegalArgumentException("Missing authenticated context");
        return token;
    }

    private static void add(UriComponentsBuilder uri, java.util.Map<String, Object> values, String name, Object value) {
        if (value != null && !value.toString().isBlank()) {
            uri.queryParam(name, "{" + name + "}");
            values.put(name, value);
        }
    }

    private static boolean valid(EventData data) {
        return data != null && data.id() > 0 && "PUBLISHED".equals(data.status())
                && data.remainingSeats() != null && data.remainingSeats() >= 0 && data.price() != null;
    }

    @JsonIgnoreProperties(ignoreUnknown = true)
    record EventData(long id, String title, String venue, Instant startsAt, BigDecimal price,
                     String categorie, String status, Integer remainingSeats) {
        EventView safe() {
            return new EventView(id, truncate(title), truncate(venue), startsAt, price, categorie, remainingSeats);
        }
    }

    // Omit free-form description and private organizer identity from model input.
    public record EventView(long id, String title, String venue, Instant startsAt, BigDecimal price,
                            String categorie, int remainingSeats) {}

    public record Result(String status, List<EventView> events) {
        static Result error(String status) { return new Result(status, List.of()); }
    }

    private static String truncate(String input) {
        return input == null ? "" : input.substring(0, Math.min(150, input.length()));
    }
}
