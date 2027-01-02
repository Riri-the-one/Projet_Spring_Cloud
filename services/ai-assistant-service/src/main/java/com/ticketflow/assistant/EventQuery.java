package com.ticketflow.assistant;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.regex.Pattern;
import tools.jackson.databind.JsonNode;

/** Normalise la proposition du modèle, puis revérifie les critères sur chaque ligne. */
record EventQuery(String tool, Map<String,Object> args, boolean exclusiveMax, boolean available) {
    private static final Pattern ID = Pattern.compile("(?iuU)(?:#|\\b(?:id|event|événement|evenement|référence)\\s*[:°]?\\s*)([1-9]\\d*)\\b");
    private static final Pattern MAX = Pattern.compile("(?iuU)\\b(moins de|under|below|less than|au plus|jusqu['’]à|budget(?: de)?|max(?:imum)?|up to|at most)\\s*[:=]?\\s*(\\d+(?:[.,]\\d+)?)");
    private static final Pattern MIN = Pattern.compile("(?iuU)\\b(au moins|minimum|at least|à partir de)\\s*(\\d+(?:[.,]\\d+)?)");
    private static final Pattern CATEGORY = Pattern.compile("(?iuU)\\b(concert|conférence|conference|festival|spectacle|sport)s?\\b");
    private static final Pattern CITY = Pattern.compile("(?iuU)\\b(?:à|sur|in|at)\\s+(Rabat|Casablanca|Marrakech|Fès|Fes|Agadir|Tanger|Essaouira|Oujda|Meknès|Tétouan|El Jadida|Kenitra|Kénitra)\\b");
    private static final Set<String> FILTERS = Set.of("keyword","venue","from","to","minPrice","maxPrice","categorie","page");

    static EventQuery parse(String text, String name, JsonNode proposed, List<Long> previous) {
        if (!EventCatalog.READS.contains(name) || !proposed.isObject()) throw new IllegalArgumentException();
        var args = new HashMap<String,Object>();
        var id = ID.matcher(text);
        boolean seats = text.matches("(?isuU).*\\b(places?|seats?|stock|disponibilités?)\\b.*");
        Long requested = null;
        if (id.find()) requested = Long.valueOf(id.group(1));
        else if (previous.size() == 1 && text.matches("(?isuU)^\\s*(et |and |son |sa |its |what about |how much is it|combien en reste).*"))
            requested = previous.getFirst();
        if (requested != null) {
            name = seats ? "get_remaining_seats" : "get_event";
            args.put("eventId", requested);
        } else {
            name = "search_events";
            for (String key : proposed.propertyNames()) {
                var value = proposed.get(key);
                if (value.isNull() || key.equals("eventId")) continue;
                if (!FILTERS.contains(key)) throw new IllegalArgumentException();
                String s = value.asString("").strip();
                if (s.isBlank() || s.equalsIgnoreCase("null")) continue;
                if (s.length() > 100 || s.codePoints().anyMatch(Character::isISOControl)) throw new IllegalArgumentException();
                switch (key) {
                    case "from","to" -> {
                        // Les petits modèles remplissent parfois les paramètres optionnels avec des dates d'exemple.
                        if (text.matches("(?s).*\\b(19|20)\\d{2}\\b.*")) args.put(key, Instant.parse(s).toString());
                    }
                    case "minPrice","maxPrice" -> {
                        if (!s.matches("\\d{1,10}(\\.\\d{1,2})?")) throw new IllegalArgumentException();
                        var amount = new BigDecimal(s);
                        if (text.replace(',','.').contains(amount.stripTrailingZeros().toPlainString()))
                            args.put(key, amount);
                    }
                    case "page" -> { if (!s.equals("0")) throw new IllegalArgumentException(); }
                    case "categorie" -> args.put(key, s.toUpperCase(Locale.ROOT));
                    default -> {
                        if (text.toLowerCase(Locale.ROOT).contains(s.toLowerCase(Locale.ROOT))) args.put(key,s);
                    }
                }
            }
        }
        var category = CATEGORY.matcher(text);
        var city = CITY.matcher(text);
        var max = MAX.matcher(text);
        var min = MIN.matcher(text);
        boolean exclusive = false;
        if (category.find()) {
            String kind = category.group(1).toUpperCase(Locale.ROOT).replace('É','E');
            args.put("categorie", kind);
            if (String.valueOf(args.get("keyword")).matches("(?iuU)" + category.group(1) + "s?")) args.remove("keyword");
        }
        if (city.find()) {
            args.put("venue",city.group(1));
            if (city.group(1).equalsIgnoreCase((String) args.get("keyword"))) args.remove("keyword");
        }
        if (max.find()) {
            args.put("maxPrice", new BigDecimal(max.group(2).replace(',','.')));
            args.remove("minPrice");
            exclusive = max.group(1).matches("(?iuU)moins de|under|below|less than");
        }
        if (min.find()) args.put("minPrice", new BigDecimal(min.group(2).replace(',','.')));
        return new EventQuery(name, Map.copyOf(args), exclusive,
                text.matches("(?isuU).*\\b(disponibles?|available|non complet|not sold out)\\b.*"));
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
                case "maxPrice" -> event.price().compareTo((BigDecimal)filter.getValue()) < (exclusiveMax ? 0 : 1);
                default -> false;
            };
            if (!ok) return false;
        }
        return true;
    }
}
