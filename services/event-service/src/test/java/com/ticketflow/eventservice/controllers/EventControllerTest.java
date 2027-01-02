package com.ticketflow.eventservice.controllers;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.junit.jupiter.api.BeforeEach;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.jwt.JwtDecoder;
import org.springframework.test.context.bean.override.mockito.MockitoBean;

import static org.mockito.Mockito.when;

@SpringBootTest(properties = "eureka.client.enabled=false")
@AutoConfigureMockMvc
class EventControllerTest {

    @Autowired
    MockMvc mockMvc;
    @Autowired
    com.ticketflow.eventservice.service.EventSeatHoldService seatHolds;
    @Autowired
    org.springframework.jdbc.core.JdbcTemplate jdbc;
    @MockitoBean
    private JwtDecoder jwtDecoder;

    @BeforeEach
    void prepareOrganizerToken() {
        String token = "organizer-test-token";

        when(jwtDecoder.decode(token)).thenReturn(Jwt.withTokenValue(token)
                .header("alg", "RS256")
                .claim("aud", java.util.List.of("ticketflow-api"))
                .claim("iss", "https://keycloak.test/realms/ticketflow")
                .subject("organizer-test")
                .claim("realm_access", java.util.Map.of("roles", java.util.List.of("ORGANIZER")))
                .build());
    }

    private static String body(String title, Instant startsAt, int capacity) {
        return """
                {"title":"%s","description":"Live","venue":"Casablanca","startsAt":"%s","price":150.00,"capacity":%d}
                """.formatted(title, startsAt, capacity);
    }

    private static String body(String title, int capacity) {
        return body(title, Instant.now().plus(30, ChronoUnit.DAYS), capacity);
    }

    private static String uniqueTitle(String prefix) {
        return prefix + "-" + UUID.randomUUID();
    }

    /** Creates a DRAFT event and returns its id, read from the Location header. */
    private String createEvent(String title, int capacity) throws Exception {
        String location = mockMvc.perform(post("/api/events")
                        .header("Authorization", "Bearer organizer-test-token")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(body(title, capacity)))
                .andExpect(status().isCreated())
                .andReturn().getResponse().getHeader("Location");

        return location.substring(location.lastIndexOf('/') + 1);
    }

    @Test
    void createReturns201WithLocationAndADraft() throws Exception {
        mockMvc.perform(post("/api/events")
                        .header("Authorization", "Bearer organizer-test-token")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(body(uniqueTitle("concert"), 100)))
                .andExpect(status().isCreated())
                .andExpect(header().exists("Location"))
                .andExpect(jsonPath("$.status").value("DRAFT"))
                .andExpect(jsonPath("$.capacity").value(100));
    }

    @Test
    void rejectsABlankTitleAndAZeroCapacity() throws Exception {
        mockMvc.perform(post("/api/events")
                        .header("Authorization", "Bearer organizer-test-token")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(body("", 0)))
                .andExpect(status().isBadRequest());
    }

    @Test
    void rejectsAStartDateInThePast() throws Exception {
        mockMvc.perform(post("/api/events")
                        .header("Authorization", "Bearer organizer-test-token")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(body(uniqueTitle("old"), Instant.now().minus(1, ChronoUnit.DAYS), 100)))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.detail").value(org.hamcrest.Matchers.startsWith("startsAt : ")));
    }

    @Test
    void theCatalogListsOnlyPublishedEvents() throws Exception {
        String draftTitle = uniqueTitle("draft");
        String publishedTitle = uniqueTitle("published");
        createEvent(draftTitle, 100);
        String publishedId = createEvent(publishedTitle, 100);

        mockMvc.perform(post("/api/events/{id}/publish", publishedId)
                        .header("Authorization", "Bearer organizer-test-token"))
                .andExpect(status().isOk());

        mockMvc.perform(get("/api/events"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[?(@.title=='" + publishedTitle + "')]").isNotEmpty())
                .andExpect(jsonPath("$[?(@.title=='" + draftTitle + "')]").isEmpty());
    }

    @Test
    void publishThenClose() throws Exception {
        String id = createEvent(uniqueTitle("flow"), 100);

        mockMvc.perform(post("/api/events/{id}/publish", id)
                        .header("Authorization", "Bearer organizer-test-token"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("PUBLISHED"));

        mockMvc.perform(post("/api/events/{id}/close", id)
                        .header("Authorization", "Bearer organizer-test-token"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("CLOSED"));
    }

    @Test
    void invalidTransitionsReturn409() throws Exception {
        String id = createEvent(uniqueTitle("transition"), 100);

        mockMvc.perform(post("/api/events/{id}/close", id)
                        .header("Authorization", "Bearer organizer-test-token"))
                .andExpect(status().isConflict());

        mockMvc.perform(post("/api/events/{id}/publish", id)
                        .header("Authorization", "Bearer organizer-test-token"))
                .andExpect(status().isOk());

        mockMvc.perform(post("/api/events/{id}/publish", id)
                        .header("Authorization", "Bearer organizer-test-token"))
                .andExpect(status().isConflict());
    }
    @Test
    void theCapacityOfAPublishedEventCanGrowButNotShrink() throws Exception {
        String title = uniqueTitle("capacity");
        String id = createEvent(title, 100);

        mockMvc.perform(post("/api/events/{id}/publish", id)
                        .header("Authorization", "Bearer organizer-test-token"))
                .andExpect(status().isOk());

        mockMvc.perform(put("/api/events/{id}", id)
                        .header("Authorization", "Bearer organizer-test-token")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(body(title, 50)))
                .andExpect(status().isConflict());

        mockMvc.perform(put("/api/events/{id}", id)
                        .header("Authorization", "Bearer organizer-test-token")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(body(title, 150)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.capacity").value(150));
    }
    @Test
    void eventDetailIsVisibleOnlyAfterPublication() throws Exception {
        String id = createEvent(uniqueTitle("visibility"), 100);

        mockMvc.perform(get("/api/events/{id}", id))
                .andExpect(status().isNotFound());

        mockMvc.perform(post("/api/events/{id}/publish", id)
                        .header("Authorization", "Bearer organizer-test-token"))
                .andExpect(status().isOk());

        mockMvc.perform(get("/api/events/{id}", id))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("PUBLISHED"));
    }
    @Test
    void anotherOrganizerCannotPublishTheEvent() throws Exception {
        String id = createEvent(uniqueTitle("owner"), 100);
        String otherToken = "other-organizer-token";

        when(jwtDecoder.decode(otherToken)).thenReturn(Jwt.withTokenValue(otherToken)
                .header("alg", "RS256")
                .claim("aud", java.util.List.of("ticketflow-api"))
                .claim("iss", "https://keycloak.test/realms/ticketflow")
                .subject("other-organizer")
                .claim("realm_access", java.util.Map.of("roles", java.util.List.of("ORGANIZER")))
                .build());

        mockMvc.perform(post("/api/events/{id}/publish", id)
                        .header("Authorization", "Bearer " + otherToken))
                .andExpect(status().isForbidden());

        mockMvc.perform(post("/api/events/{id}/publish", id)
                        .header("Authorization", "Bearer organizer-test-token"))
                .andExpect(status().isOk());
    }
    @Test
    void catalogSearchMatchesPublishedTitlesAndPaginates() throws Exception {
        String keyword = uniqueTitle("catalogue");
        String title = "Concert " + keyword;
        String id = createEvent(title, 100);
        createEvent("Brouillon " + keyword, 100);

        mockMvc.perform(post("/api/events/{id}/publish", id)
                        .header("Authorization", "Bearer organizer-test-token"))
                .andExpect(status().isOk());

        mockMvc.perform(get("/api/events")
                        .param("keyword", keyword)
                        .param("page", "0")
                        .param("size", "1"))
                .andExpect(status().isOk())
                .andExpect(header().string("X-Total-Count", "1"))
                .andExpect(jsonPath("$[0].title").value(title));

        mockMvc.perform(get("/api/events")
                        .param("keyword", keyword)
                        .param("page", "1")
                        .param("size", "1"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$").isEmpty());
    }
    @Test
    void myEventsRequiresLoginAndIncludesMyDraft() throws Exception {
        String title = uniqueTitle("my-draft");
        createEvent(title, 100);

        mockMvc.perform(get("/api/events/mine"))
                .andExpect(status().isUnauthorized());

        mockMvc.perform(get("/api/events/mine")
                        .header("Authorization", "Bearer organizer-test-token"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[?(@.title=='" + title + "')]").isNotEmpty());
    }
    @Test
    void administratorSeesEveryEventWithItsOrganizer() throws Exception {
        givenUser("karim-token", "karim-id", "karim", "ORGANIZER");
        givenUser("amina-token", "amina-id", "amina", "ADMIN");
        String title = uniqueTitle("karim-event");

        String location = mockMvc.perform(post("/api/events")
                        .header("Authorization", "Bearer karim-token")
                        .contentType(MediaType.APPLICATION_JSON).content(body(title, 10)))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.organizer").value("karim"))
                .andReturn().getResponse().getHeader("Location");
        String id = location.substring(location.lastIndexOf('/') + 1);

        mockMvc.perform(get("/api/events/mine").header("Authorization", "Bearer amina-token"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[?(@.title=='" + title + "')].organizer").value("karim"));
        // Another organizer sees neither the event nor its owner.
        mockMvc.perform(get("/api/events/mine").header("Authorization", "Bearer organizer-test-token"))
                .andExpect(jsonPath("$[?(@.title=='" + title + "')]").isEmpty());

        mockMvc.perform(post("/api/events/{id}/publish", id).header("Authorization", "Bearer amina-token"))
                .andExpect(status().isOk());
        // The public catalog does not disclose the organizer account.
        mockMvc.perform(get("/api/events/{id}", id))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.organizer").doesNotExist());
    }

    private void givenUser(String token, String subject, String username, String role) {
        when(jwtDecoder.decode(token)).thenReturn(Jwt.withTokenValue(token)
                .header("alg", "RS256")
                .claim("aud", java.util.List.of("ticketflow-api"))
                .claim("iss", "https://keycloak.test/realms/ticketflow")
                .claim("preferred_username", username)
                .subject(subject)
                .claim("realm_access", java.util.Map.of("roles", java.util.List.of(role)))
                .build());
    }

    @Test
    void unknownEventReturns404() throws Exception {
        mockMvc.perform(get("/api/events/{id}", 999999))
                .andExpect(status().isNotFound());
    }

    @Test
    void remainingSeatsFollowActiveHoldsAndReleases() throws Exception {
        String id = createEvent(uniqueTitle("stock"), 3);
        mockMvc.perform(post("/api/events/{id}/publish", id)
                        .header("Authorization", "Bearer organizer-test-token"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.remainingSeats").value(3));
        long eventId = Long.parseLong(id);
        org.assertj.core.api.Assertions.assertThat(seatHolds.hold(eventId, "request-a", 3)).isTrue();
        mockMvc.perform(get("/api/events/{id}", id))
                .andExpect(status().isOk()).andExpect(jsonPath("$.remainingSeats").value(0));
        mockMvc.perform(get("/api/events").param("keyword", "stock"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[?(@.id==" + id + ")].remainingSeats").value(org.hamcrest.Matchers.contains(0)));
        seatHolds.release(eventId, "request-a");
        mockMvc.perform(get("/api/events/{id}", id))
                .andExpect(status().isOk()).andExpect(jsonPath("$.remainingSeats").value(3));
    }

    @Test
    void filtersAreCombinedAndInvalidBoundsRejected() throws Exception {
        String title = uniqueTitle("filters");
        Instant date = Instant.now().plus(30, ChronoUnit.DAYS);
        String json = body(title, date, 10).replace("}", ",\"categorie\":\"CONCERT\"}");
        String location = mockMvc.perform(post("/api/events")
                        .header("Authorization", "Bearer organizer-test-token")
                        .contentType(MediaType.APPLICATION_JSON).content(json))
                .andExpect(status().isCreated()).andReturn().getResponse().getHeader("Location");
        String id = location.substring(location.lastIndexOf('/') + 1);
        mockMvc.perform(post("/api/events/{id}/publish", id)
                        .header("Authorization", "Bearer organizer-test-token")).andExpect(status().isOk());
        mockMvc.perform(get("/api/events").param("keyword", title).param("venue", "Casablanca")
                        .param("from", date.minusSeconds(1).toString()).param("to", date.plusSeconds(1).toString())
                        .param("minPrice", "100").param("maxPrice", "150").param("categorie", "CONCERT"))
                .andExpect(status().isOk()).andExpect(header().string("X-Total-Count", "1"))
                .andExpect(jsonPath("$[0].id").value(Integer.parseInt(id)));
        mockMvc.perform(get("/api/events").param("keyword", title).param("categorie", "SPORT"))
                .andExpect(status().isOk()).andExpect(header().string("X-Total-Count", "0"));
        mockMvc.perform(get("/api/events").param("minPrice", "200").param("maxPrice", "10"))
                .andExpect(status().isBadRequest());
    }

    @Test
    void auditRecordsAuthenticatedActorAndSuccessfulTransitionsOnly() throws Exception {
        String id = createEvent(uniqueTitle("audit"), 10);
        mockMvc.perform(post("/api/events/{id}/close", id)
                        .header("Authorization", "Bearer organizer-test-token")).andExpect(status().isConflict());
        mockMvc.perform(post("/api/events/{id}/publish", id)
                        .header("Authorization", "Bearer organizer-test-token")).andExpect(status().isOk());
        mockMvc.perform(post("/api/events/{id}/close", id)
                        .header("Authorization", "Bearer organizer-test-token")).andExpect(status().isOk());
        var rows = jdbc.queryForList("SELECT action, actor_subject, actor_issuer FROM event_audit WHERE event_id = ? ORDER BY id",
                Long.parseLong(id));
        org.assertj.core.api.Assertions.assertThat(rows).extracting(row -> row.get("action"))
                .containsExactly("CREATED", "PUBLISHED", "CLOSED");
        org.assertj.core.api.Assertions.assertThat(rows).allSatisfy(row -> {
            org.assertj.core.api.Assertions.assertThat(row.get("actor_subject")).isEqualTo("organizer-test");
            org.assertj.core.api.Assertions.assertThat(row.get("actor_issuer")).isEqualTo("https://keycloak.test/realms/ticketflow");
        });
    }
}
