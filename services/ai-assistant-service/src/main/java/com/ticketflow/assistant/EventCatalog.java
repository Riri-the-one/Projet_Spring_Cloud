package com.ticketflow.assistant;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import java.math.BigDecimal;
import java.time.Instant;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.springframework.ai.chat.model.ToolContext;
import org.springframework.ai.support.ToolCallbacks;
import org.springframework.ai.tool.ToolCallback;
import org.springframework.context.ApplicationContext;
import org.springframework.stereotype.Component;
import org.springframework.util.ClassUtils;
import tools.jackson.databind.json.JsonMapper;

/** Liaison optionnelle au seul composant de Manar, absent sur main. */
@Component
class EventCatalog {
    private static final String TYPE = "com.ticketflow.assistant.tools.EventTools";
    static final Set<String> READS = Set.of("search_events", "get_event", "get_remaining_seats");
    private final List<ToolCallback> callbacks;
    private final String tokenKey;

    EventCatalog(ApplicationContext context) throws ReflectiveOperationException {
        if (!ClassUtils.isPresent(TYPE, context.getClassLoader())) {
            callbacks = List.of();
            tokenKey = null;
            return;
        }
        Class<?> type = ClassUtils.forName(TYPE, context.getClassLoader());
        tokenKey = (String) type.getField("ACCESS_TOKEN").get(null);
        callbacks = allowed(context.getBean(type));
    }

    static List<ToolCallback> allowed(Object bean) {
        var tools = Arrays.stream(ToolCallbacks.from(bean))
                .filter(t -> READS.contains(t.getToolDefinition().name())).toList();
        if (tools.size() != READS.size()) throw new IllegalStateException("EventTools contract");
        return tools;
    }

    List<ToolCallback> tools() { return callbacks; }

    Map<String,Object> context(String token) {
        return tokenKey == null ? Map.of() : Map.of(tokenKey, token);
    }

    @JsonIgnoreProperties(ignoreUnknown = true)
    record Event(long id, String title, String venue, Instant startsAt, BigDecimal price,
                 String categorie, Integer remainingSeats, String status) {
        boolean published() {
            // EventView ne porte pas status : Manar vérifie PUBLISHED avant la projection.
            return status == null || "PUBLISHED".equals(status);
        }
        void validate() {
            if (id <= 0 || !label(title) || !label(venue) || startsAt == null || price == null
                    || price.signum() < 0 || price.precision() > 16 || Math.abs((long) price.scale()) > 8
                    || remainingSeats != null && remainingSeats < 0) throw new IllegalStateException();
        }
        private static boolean label(String s) {
            return s != null && !s.isBlank() && s.length() <= 150 && !s.matches("(?s).*[\\p{Cc}\\p{Cf}].*");
        }
    }
    record Result(String status, List<Event> events) {}

    List<Event> read(String name, Map<String,Object> args, Map<String,Object> context) {
        ToolCallback tool = tools().stream().filter(t -> t.getToolDefinition().name().equals(name))
                .findFirst().orElseThrow();
        var json = JsonMapper.shared();
        String response = tool.call(json.writeValueAsString(args), new ToolContext(context));
        if (response == null || response.length() > 24000) throw new IllegalStateException();
        var result = json.readValue(response, Result.class);
        if ("Événement introuvable".equals(result.status())) return List.of();
        if (!"OK".equals(result.status()) || result.events().size() > 10) throw new IllegalStateException();
        return result.events().stream().filter(Event::published).peek(Event::validate).toList();
    }
}
