package com.ticketflow.assistant;

import java.math.BigDecimal;
import java.util.Map;
import java.util.regex.Pattern;

/** Le contrat Event est NUMERIC(10,2) ; l'API n'accepte que des bornes inclusives. */
final class EventPrices {
    private static final BigDecimal STEP = new BigDecimal("0.01");
    private static final String AMOUNT = "((?:\\d{1,3}(?:\\h\\d{3})+|\\d{1,8})(?:[.,]\\d{1,2})?)"
            + "(?!\\d|\\h+\\d|[.,/-]\\d|:\\d)";
    private static final Pattern RANGE = Pattern.compile("(?iuU)\\b(moins de|under|below|less than|au plus|"
            + "jusqu['’][aà]|budget(?: de)?|max(?:imum)?|up to|at most|au moins|min(?:imum)?|at least|"
            + "[aà] partir de|plus de|more than|over|above)\\h*[:=]?\\h*" + AMOUNT);
    private static final Pattern EXACT = Pattern.compile("(?iuU)(?<![\\d#.,/:-])\\b" + AMOUNT + "\\h*(?:dh|mad)\\b");
    private static final Pattern DECIMAL = Pattern.compile("(?iuU)(?:^|\\b(?:prix|price|à|at)\\h*[:=]?\\h*)"
            + "(\\d{1,8}[.,]\\d{1,2})(?![\\d./-])");
    private static final Pattern PAID = Pattern.compile("(?iuU)\\b(payante?s?|paid)\\b");
    private static final Pattern FREE = Pattern.compile("(?iuU)\\b(gratuite?s?|free)\\b");

    private EventPrices() {}

    static boolean hasCalendarYear(String text) {
        String other = RANGE.matcher(text).replaceAll(" ");
        other = EXACT.matcher(other).replaceAll(" ");
        other = DECIMAL.matcher(other).replaceAll(" ");
        return other.matches("(?s).*\\b(?:19|20)\\d{2}\\b.*");
    }

    static boolean containsFilter(String text) {
        return RANGE.matcher(text).find() || EXACT.matcher(text).find() || DECIMAL.matcher(text).find()
                || PAID.matcher(text).find() || FREE.matcher(text).find();
    }

    static void apply(String text, Map<String,Object> args) {
        if (PAID.matcher(text).find()) args.put("minPrice", STEP);
        if (FREE.matcher(text).find()) args.put("maxPrice", BigDecimal.ZERO);
        var range = RANGE.matcher(text);
        boolean bounded = false;
        while (range.find()) {
            bounded = true;
            var value = amount(range.group(2));
            String op = range.group(1).toLowerCase(java.util.Locale.ROOT);
            switch (op) {
                case "plus de", "more than", "over", "above" -> minimum(args, value.add(STEP));
                case "au moins", "minimum", "min", "at least", "à partir de", "a partir de" -> minimum(args, value);
                case "moins de", "under", "below", "less than" -> maximum(args, value.subtract(STEP));
                default -> maximum(args, value);
            }
        }
        var exact = EXACT.matcher(text);
        var decimal = DECIMAL.matcher(text);
        if (!bounded && (exact.find() || decimal.find())) {
            var value = amount(exact.hasMatch() ? exact.group(1) : decimal.group(1));
            minimum(args, value);
            maximum(args, value);
        }
    }

    private static void minimum(Map<String,Object> args, BigDecimal amount) {
        args.merge("minPrice", amount, (a,b) -> ((BigDecimal)a).max((BigDecimal)b));
    }

    private static void maximum(Map<String,Object> args, BigDecimal amount) {
        args.merge("maxPrice", amount, (a,b) -> ((BigDecimal)a).min((BigDecimal)b));
    }

    private static BigDecimal amount(String value) {
        return new BigDecimal(value.replaceAll("\\h", "").replace(',', '.'));
    }
}
