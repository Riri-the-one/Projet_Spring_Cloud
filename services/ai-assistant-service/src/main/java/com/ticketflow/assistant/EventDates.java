package com.ticketflow.assistant;

import java.time.DayOfWeek;
import java.time.LocalDate;
import java.time.ZoneId;
import java.time.temporal.TemporalAdjusters;
import java.util.Map;
import java.util.regex.Pattern;

/** Fenêtre civile [début, fin) ; deux minuits locaux ne sont pas forcément distants de 24 h. */
record EventDates(LocalDate start, LocalDate end) {
    static final Pattern RELATIVE = Pattern.compile(
            "(?iuU)\\b(aujourd['’]hui|today|demain|tomorrow|ce week[- ]?end|this week[- ]?end|"
            + "ce mois(?:[- ]ci)?|this month|(?:le )?mois prochain|next month)\\b");

    static EventDates resolve(String text, LocalDate today) {
        var match = RELATIVE.matcher(text);
        if (!match.find()) return null;
        var month = today.withDayOfMonth(1);
        String term = match.group().toLowerCase(java.util.Locale.ROOT);
        if (term.contains("week")) {
            var saturday = today.with(TemporalAdjusters.previousOrSame(DayOfWeek.MONDAY)).plusDays(5);
            return new EventDates(saturday, saturday.plusDays(2));
        }
        if (term.endsWith("prochain") || term.startsWith("next"))
            return new EventDates(month.plusMonths(1), month.plusMonths(2));
        if (term.startsWith("ce mois") || term.endsWith("month"))
            return new EventDates(month, month.plusMonths(1));
        var day = term.equals("demain") || term.equals("tomorrow") ? today.plusDays(1) : today;
        return new EventDates(day, day.plusDays(1));
    }

    void apply(Map<String,Object> args, ZoneId zone) {
        args.put("from", start.atStartOfDay(zone).toInstant().toString());
        args.put("to", end.atStartOfDay(zone).toInstant().toString());
    }
}
