package com.ticketflow.assistant;

import static org.assertj.core.api.Assertions.assertThat;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;
import tools.jackson.databind.json.JsonMapper;

class EventQueryTest {
    private static final Clock CLOCK = Clock.fixed(Instant.parse("2026-12-30T23:30:00Z"),
            ZoneId.of("+01:00"));

    private EventQuery query(String text) {
        var proposal = JsonMapper.shared().readTree("""
                {"minPrice":1,"maxPrice":12,"eventId":777,"keyword":"Rabat","categorie":"SPORT"}
                """);
        return EventQuery.parse(text, "search_events", proposal, List.of(), LocalDate.now(CLOCK), CLOCK.getZone());
    }

    private EventCatalog.Event event(Instant start, String price) {
        return new EventCatalog.Event(12,"Atlas","Rabat",start,new BigDecimal(price),"CONCERT",1,"PUBLISHED");
    }

    @ParameterizedTest
    @CsvSource({
        "ce mois-ci, 2026-11-30T23:00:00Z, 2026-12-31T23:00:00Z",
        "this month, 2026-11-30T23:00:00Z, 2026-12-31T23:00:00Z",
        "aujourd’hui, 2026-12-30T23:00:00Z, 2026-12-31T23:00:00Z",
        "today, 2026-12-30T23:00:00Z, 2026-12-31T23:00:00Z",
        "demain, 2026-12-31T23:00:00Z, 2027-01-01T23:00:00Z",
        "tomorrow, 2026-12-31T23:00:00Z, 2027-01-01T23:00:00Z",
        "ce week-end, 2027-01-01T23:00:00Z, 2027-01-03T23:00:00Z",
        "this weekend, 2027-01-01T23:00:00Z, 2027-01-03T23:00:00Z",
        "le mois prochain, 2026-12-31T23:00:00Z, 2027-01-31T23:00:00Z",
        "next month, 2026-12-31T23:00:00Z, 2027-01-31T23:00:00Z"
    })
    void civilBoundsAndOtherFilters(String phrase, Instant from, Instant to) {
        var q = query("concerts disponibles à Rabat " + phrase + " à moins de 1 500,50 DH");
        assertThat(q.parameters()).containsEntry("from",from.toString()).containsEntry("to",to.toString())
                .containsEntry("venue","Rabat").containsEntry("categorie","CONCERT").doesNotContainKey("keyword");
        assertThat(q.matches(event(from.minusNanos(1),"10"))).isFalse();
        assertThat(q.matches(event(from,"1500.49"))).isTrue();
        assertThat(q.matches(event(from,"1500.50"))).isFalse();
        assertThat(q.matches(event(to.minusNanos(1),"0"))).isTrue();
        assertThat(q.matches(event(to,"0"))).isFalse();
    }

    @Test void sundayIncludesSaturdayAndLeapDayUsesLocalMidnight() {
        var clock = Clock.fixed(Instant.parse("2024-03-03T17:00:00Z"),ZoneId.of("Europe/Paris"));
        assertThat(EventDates.resolve("this weekend",LocalDate.now(clock)))
                .isEqualTo(new EventDates(LocalDate.of(2024,3,2),LocalDate.of(2024,3,4)));
        var leap = Clock.offset(clock,java.time.Duration.ofDays(-3));
        assertThat(EventDates.resolve("aujourd'hui",LocalDate.now(leap)).end()).isEqualTo(LocalDate.of(2024,3,1));
    }

    @ParameterizedTest
    @ValueSource(strings={"1 500,50 DH","1500.50","1\u00a0500,50 MAD","1\u202f500.50"})
    void pricesAndStrictBounds(String value) {
        var at = event(CLOCK.instant(),"1500.50");
        assertThat(query("au plus "+value).matches(at)).isTrue();
        assertThat(query("under "+value).matches(at)).isFalse();
        assertThat(query("over "+value).matches(at)).isFalse();
        assertThat(query("au moins "+value).matches(at)).isTrue();
        assertThat(query("au moins 1 500 DH et au plus "+value).matches(at)).isTrue();
    }

    @Test void aCopiedBudgetQuestionIsNotATitle() {
        String text = "Concerts à Rabat à moins de 1 500,50 DH";
        var args = JsonMapper.shared().createObjectNode().put("keyword",text).put("maxPrice",1);
        var q = EventQuery.parse(text,"search_events",args,List.of(),LocalDate.now(CLOCK),CLOCK.getZone());
        assertThat(q.parameters()).doesNotContainKey("keyword").containsEntry("maxPrice",new BigDecimal("1500.49"));
        assertThat(query("1500.50").matches(event(CLOCK.instant(),"1500.51"))).isFalse();
    }

    @Test void pricesAreNotIdsOrDates() {
        assertThat(query("event 1 500 DH").parameters()).containsEntry("maxPrice",new BigDecimal("1500"));
        assertThat(query("1500 MAD").matches(event(CLOCK.instant(),"1500.01"))).isFalse();
        assertThat(query("à partir de 2027-01-01").parameters()).doesNotContainKeys("minPrice","maxPrice","eventId");
        assertThat(query("event #12").parameters()).containsOnlyKeys("eventId");
        assertThat(query("paid events under 0.01").impossible()).isTrue();
        assertThat(query("free events").matches(event(CLOCK.instant(),"0.01"))).isFalse();
        assertThat(query("paid events").matches(event(CLOCK.instant(),"0.01"))).isTrue();
    }

    @Test void modelCannotTurnBudgetIntoDateOrReuseAPreviousEventForNewFilters() {
        var proposal = JsonMapper.shared().readTree("""
                {"from":"2030-01-01T00:00:00Z","to":"2030-02-01T00:00:00Z","eventId":1999}
                """);
        var q = EventQuery.parse("Et les concerts à moins de 1999 MAD ?", "get_event", proposal,
                List.of(12L),LocalDate.now(CLOCK),CLOCK.getZone());
        assertThat(q.tool()).isEqualTo("search_events");
        assertThat(q.parameters()).containsOnlyKeys("categorie","maxPrice");
    }
}
