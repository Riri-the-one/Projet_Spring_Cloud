package com.ticketflow.assistant;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.regex.Pattern;
import tools.jackson.databind.JsonNode;

/** Normalise la proposition du modèle, puis revérifie les critères sur chaque ligne. */
record EventQuery(String tool, Map<String,Object> args, boolean available) {
    static final Pattern ID = Pattern.compile("(?iuU)(?:#|\\b(?:id|event|événement|evenement|référence)\\s*[:°]?\\s*)"
            + "([1-9]\\d*)\\b(?![.,/-]\\d|\\h*(?:dh|mad)\\b|\\h+\\d{3}\\b)");
    private static final Pattern CATEGORY = Pattern.compile("(?iuU)\\b(concert|conférence|conference|festival|spectacle|sport)s?\\b");
    private static final Pattern CITY = Pattern.compile("(?iuU)\\b(?:à|sur|in|at)\\s+(Rabat|Casablanca|Marrakech|Fès|Fes|Agadir|Tanger|Essaouira|Oujda|Meknès|Tétouan|El Jadida|Kenitra|Kénitra)\\b");
    private static final Set<String> FILTERS = Set.of("keyword","venue","from","to","minPrice","maxPrice","categorie","page");

    static boolean isSearch(String text) {
        return CATEGORY.matcher(text).find() || EventPrices.containsFilter(text) || EventDates.RELATIVE.matcher(text).find()
                || text.matches("(?isuU).*\\b(events?|[ée]v[ée]nements?|payante?s?|gratuite?s?|paid|free)\\b.*");
    }

    static EventQuery reference(String text, long id) {
        boolean seats = text.matches("(?isuU).*\\b(places?|seats?|stock|disponibilités?|availability)\\b.*");
        return new EventQuery(seats ? "get_remaining_seats" : "get_event", Map.of("eventId",id), false);
    }

    static EventQuery parse(String text, String name, JsonNode proposed, List<Long> previous,
                            LocalDate today, ZoneId zone) {
        if (!EventCatalog.READS.contains(name) || !proposed.isObject()) throw new IllegalArgumentException();
        var args = new HashMap<String,Object>();
        var dates = EventDates.resolve(text, today);
        var id = ID.matcher(text);
        Long requested = null;
        if (id.find()) requested = Long.valueOf(id.group(1));
        else if (!isSearch(text) && previous.size() == 1 && text.matches("(?isuU)^\\s*(et |and |son |sa |its |what about |how much is it|combien en reste).*"))
            requested = previous.getFirst();
        if (requested != null) {
            name = reference(text, requested).tool();
            args.put("eventId", requested);
        } else {
            name = "search_events";
            for (String key : proposed.propertyNames()) {
                var value = proposed.get(key);
                if (value.isNull() || key.equals("eventId") || key.equals("minPrice") || key.equals("maxPrice")) continue;
                if (dates != null && (key.equals("from") || key.equals("to"))) continue;
                if (!FILTERS.contains(key)) throw new IllegalArgumentException();
                String s = value.asString("").strip();
                if (s.isBlank() || s.equalsIgnoreCase("null")) continue;
                if (s.length() > 100 || s.codePoints().anyMatch(Character::isISOControl)) throw new IllegalArgumentException();
                switch (key) {
                    case "from","to" -> {
                        // Les petits modèles remplissent parfois les paramètres optionnels avec des dates d'exemple.
                        if (EventPrices.hasCalendarYear(text)) args.put(key, Instant.parse(s).toString());
                    }
                    case "page" -> { if (!s.equals("0")) throw new IllegalArgumentException(); }
                    case "categorie" -> {
                        if (s.equalsIgnoreCase("AUTRE") && text.matches("(?isuU).*\\bautres?\\b.*"))
                            args.put(key, "AUTRE");
                    }
                    default -> {
                        if (text.toLowerCase(Locale.ROOT).contains(s.toLowerCase(Locale.ROOT))
                                && !EventDates.RELATIVE.matcher(s).find() && !EventPrices.containsFilter(s)
                                && !CITY.matcher(s).find() && !CATEGORY.matcher(s).matches()
                                && !s.matches("(?iuU)(?:events?|[ée]v[ée]nements?|gratuite?s?|payante?s?|free|paid|places?|seats?|available|disponibles?|\\d[\\d\\h.,]*(?:dh|mad)?)"))
                            args.put(key,s);
                    }
                }
            }
        }
        var category = CATEGORY.matcher(text);
        var city = CITY.matcher(text);
        if (category.find()) {
            String kind = category.group(1).toUpperCase(Locale.ROOT).replace('É','E');
            args.put("categorie", kind);
        }
        if (city.find()) {
            args.put("venue",city.group(1));
            if (city.group(1).equalsIgnoreCase((String) args.get("keyword"))) args.remove("keyword");
        }
        if (dates != null) dates.apply(args, zone);
        EventPrices.apply(text, args);
        return new EventQuery(name, Map.copyOf(args),
                text.matches("(?isuU).*\\b(disponibles?|available|non complet|not sold out)\\b.*"));
    }

    boolean impossible() {
        return args.get("maxPrice") instanceof BigDecimal max
                && max.compareTo((BigDecimal) args.getOrDefault("minPrice", BigDecimal.ZERO)) < 0;
    }

    Map<String,Object> parameters() {
        return args.containsKey("eventId") ? Map.of("eventId",args.get("eventId")) : args;
    }

    boolean matches(EventCatalog.Event event) {
        if (available && (event.remainingSeats() == null || event.remainingSeats() == 0)) return false;
        for (var filter : args.entrySet()) {
            String s = filter.getValue().toString();
            boolean ok = switch (filter.getKey()) {
                case "eventId" -> event.id() == (long) filter.getValue();
                case "keyword" -> event.title().toLowerCase(Locale.ROOT).contains(s.toLowerCase(Locale.ROOT));
                case "venue" -> s.equalsIgnoreCase(event.venue());
                case "categorie" -> s.equalsIgnoreCase(event.categorie());
                case "from" -> !event.startsAt().isBefore(Instant.parse(s));
                case "to" -> event.startsAt().isBefore(Instant.parse(s));
                case "minPrice" -> event.price().compareTo((BigDecimal)filter.getValue()) >= 0;
                case "maxPrice" -> event.price().compareTo((BigDecimal)filter.getValue()) <= 0;
                default -> false;
            };
            if (!ok) return false;
        }
        return true;
    }
}
