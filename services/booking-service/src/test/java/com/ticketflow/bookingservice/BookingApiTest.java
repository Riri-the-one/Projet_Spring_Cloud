package com.ticketflow.bookingservice;

import com.jayway.jsonpath.JsonPath;
import com.ticketflow.bookingservice.clients.CustomerClient;
import com.ticketflow.bookingservice.clients.EventClient;
import com.ticketflow.bookingservice.clients.EventStockClient;
import com.ticketflow.bookingservice.clients.EventView;
import com.ticketflow.bookingservice.exceptions.BookingRuleException;
import feign.FeignException;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.MediaType;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.jwt.JwtDecoder;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicLong;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@SpringBootTest(properties = {
        "eureka.client.enabled=false",
        "spring.kafka.listener.auto-startup=false"
})
@AutoConfigureMockMvc
class BookingApiTest {

    private static final AtomicLong EVENT_IDS =
            new AtomicLong(1000);

    @Autowired
    MockMvc mockMvc;

    @MockitoBean
    EventClient events;

    @MockitoBean
    EventStockClient stock;

    @MockitoBean
    CustomerClient customers;

    @MockitoBean
    JwtDecoder jwtDecoder;

    @BeforeEach
    void configureAuthentication() {

        when(jwtDecoder.decode(anyString()))
                .thenAnswer(invocation -> {

                    String token = invocation.getArgument(0);

                    return Jwt.withTokenValue(token)
                            .header("alg", "RS256")
                            .subject(token)
                            .issuedAt(Instant.now())
                            .expiresAt(
                                    Instant.now().plusSeconds(3600)
                            )
                            .audience(List.of("ticketflow-api"))
                            .claim(
                                    "realm_access",
                                    Map.of(
                                            "roles",
                                            List.of(roleOf(token))
                                    )
                            )
                            .build();
                });

        when(customers.resolveCustomerId(anyString()))
                .thenAnswer(invocation -> {

                    String token = invocation.getArgument(0);

                    return Long.parseLong(
                            token.replace("customer-", "")
                    );
                });
    }

    private static String roleOf(String token) {

        return switch (token) {
            case "admin" -> "ADMIN";
            case "organizer" -> "ORGANIZER";
            default -> "CUSTOMER";
        };
    }

    private MockHttpServletRequestBuilder as(
            String token,
            MockHttpServletRequestBuilder request
    ) {
        return request.header("Authorization", "Bearer " + token);
    }

    private MockHttpServletRequestBuilder authenticated(
            MockHttpServletRequestBuilder request,
            long customerId
    ) {
        return request.header(
                "Authorization",
                "Bearer customer-" + customerId
        );
    }

    private Long eventWith(
            int capacity,
            String price,
            String status,
            Instant startsAt
    ) {

        Long id = EVENT_IDS.incrementAndGet();

        when(events.get(id)).thenReturn(
                new EventView(
                        id,
                        "Jazz night",
                        startsAt,
                        new BigDecimal(price),
                        capacity,
                        status
                )
        );

        return id;
    }

    private Long publishedEvent(int capacity) {

        return eventWith(
                capacity,
                "150.00",
                "PUBLISHED",
                Instant.now().plus(30, ChronoUnit.DAYS)
        );
    }

    private FeignException feignError(int status) {

        FeignException exception =
                mock(FeignException.class);

        when(exception.status()).thenReturn(status);

        return exception;
    }

    private String body(Long eventId, int quantity) {

        return "{\"eventId\":" + eventId
                + ",\"quantity\":" + quantity + "}";
    }

    private MockHttpServletRequestBuilder bookingRequest(
            Long eventId,
            long customerId,
            int quantity,
            String key
    ) {

        return authenticated(
                post("/api/bookings"),
                customerId
        )
                .header("Idempotency-Key", key)
                .contentType(MediaType.APPLICATION_JSON)
                .content(body(eventId, quantity));
    }

    private int book(
            Long eventId,
            long customerId,
            int quantity
    ) throws Exception {

        return mockMvc.perform(
                        bookingRequest(
                                eventId,
                                customerId,
                                quantity,
                                UUID.randomUUID().toString()
                        )
                )
                .andReturn()
                .getResponse()
                .getStatus();
    }

    private Integer bookedId(
            Long eventId,
            long customerId,
            int quantity
    ) throws Exception {

        String json = mockMvc.perform(
                        bookingRequest(
                                eventId,
                                customerId,
                                quantity,
                                UUID.randomUUID().toString()
                        )
                )
                .andExpect(status().isCreated())
                .andReturn()
                .getResponse()
                .getContentAsString();

        return JsonPath.read(json, "$.id");
    }

    @Test
    void booksSeatsAndSnapshotsThePrice() throws Exception {

        Long event = publishedEvent(10);

        mockMvc.perform(
                        bookingRequest(
                                event,
                                42,
                                2,
                                UUID.randomUUID().toString()
                        )
                )
                .andExpect(status().isCreated())
                .andExpect(header().exists("Location"))
                .andExpect(jsonPath("$.status").value("PENDING"))
                .andExpect(jsonPath("$.customerId").value(42))
                .andExpect(jsonPath("$.eventTitle").value("Jazz night"))
                .andExpect(jsonPath("$.unitPrice").value(150.0))
                .andExpect(jsonPath("$.totalPrice").value(300.0));

        verify(stock).reserve(
                eq(event),
                anyString(),
                eq(2)
        );
    }

    @Test
    void rejectsInvalidRequests() throws Exception {

        Long event = publishedEvent(10);

        assertThat(book(event, 42, 0)).isEqualTo(400);

        assertThat(book(event, 42, 11)).isEqualTo(400);

        assertThat(book(0L, 42, 1)).isEqualTo(400);

        mockMvc.perform(
                        authenticated(post("/api/bookings"), 42)
                                .header(
                                        "Idempotency-Key",
                                        UUID.randomUUID().toString()
                                )
                                .contentType(MediaType.APPLICATION_JSON)
                                .content("{\"quantity\":1}")
                )
                .andExpect(status().isBadRequest());
    }

    @Test
    void rejectsUnauthenticatedRequests() throws Exception {

        Long event = publishedEvent(10);

        mockMvc.perform(
                        post("/api/bookings")
                                .header("Idempotency-Key", "test-key")
                                .contentType(MediaType.APPLICATION_JSON)
                                .content(body(event, 1))
                )
                .andExpect(status().isUnauthorized());
    }

    @Test
    void rejectsMissingIdempotencyKey() throws Exception {

        Long event = publishedEvent(10);

        mockMvc.perform(
                        authenticated(post("/api/bookings"), 42)
                                .contentType(MediaType.APPLICATION_JSON)
                                .content(body(event, 1))
                )
                .andExpect(status().isBadRequest());
    }

    @Test
    void answers404WhenTheEventDoesNotExist() throws Exception {

        FeignException notFound = feignError(404);
        when(events.get(anyLong())).thenThrow(notFound);

        assertThat(book(987654L, 42, 1))
                .isEqualTo(404);
    }

    @Test
    void refusesAnEventThatIsNotOpenOrAlreadyStarted()
            throws Exception {

        Long closed = eventWith(
                10,
                "10.00",
                "CLOSED",
                Instant.now().plus(5, ChronoUnit.DAYS)
        );

        Long draft = eventWith(
                10,
                "10.00",
                "DRAFT",
                Instant.now().plus(5, ChronoUnit.DAYS)
        );

        Long past = eventWith(
                10,
                "10.00",
                "PUBLISHED",
                Instant.now().minus(1, ChronoUnit.HOURS)
        );

        assertThat(book(closed, 42, 1)).isEqualTo(409);

        assertThat(book(draft, 42, 1)).isEqualTo(409);

        assertThat(book(past, 42, 1)).isEqualTo(409);
    }

    @Test
    void answers503WhenEventServiceIsDown() throws Exception {

        Long unreachable = publishedEvent(10);

        FeignException connectionError = feignError(-1);

        when(events.get(unreachable))
                .thenThrow(connectionError);

        Long failing = publishedEvent(10);

        FeignException serverError = feignError(500);

        when(events.get(failing))
                .thenThrow(serverError);

        assertThat(book(unreachable, 42, 1))
                .isEqualTo(503);

        assertThat(book(failing, 42, 1))
                .isEqualTo(503);
    }

    @Test
    void refusesBookingWhenEventStockIsUnavailable()
            throws Exception {

        Long event = publishedEvent(3);

        doThrow(
                new BookingRuleException(
                        "Not enough available seats"
                )
        )
                .when(stock)
                .reserve(
                        eq(event),
                        anyString(),
                        eq(4)
                );

        assertThat(book(event, 42, 4))
                .isEqualTo(409);
    }

    @Test
    void repeatedBookingDoesNotReserveSeatsTwice()
            throws Exception {

        Long event = publishedEvent(10);

        String key = UUID.randomUUID().toString();

        String first = mockMvc.perform(
                        bookingRequest(event, 42, 2, key)
                )
                .andExpect(status().isCreated())
                .andReturn()
                .getResponse()
                .getContentAsString();

        String second = mockMvc.perform(
                        bookingRequest(event, 42, 2, key)
                )
                .andExpect(status().isCreated())
                .andReturn()
                .getResponse()
                .getContentAsString();

        Integer firstId = JsonPath.read(first, "$.id");

        Integer secondId = JsonPath.read(second, "$.id");

        assertThat(firstId).isEqualTo(secondId);

        verify(stock, times(1))
                .reserve(eq(event), anyString(), eq(2));
    }

    @Test
    void rejectsIdempotencyKeyWithDifferentQuantity()
            throws Exception {

        Long event = publishedEvent(10);

        String key = UUID.randomUUID().toString();

        mockMvc.perform(
                        bookingRequest(event, 42, 2, key)
                )
                .andExpect(status().isCreated());

        mockMvc.perform(
                        bookingRequest(event, 42, 3, key)
                )
                .andExpect(status().isConflict());

        verify(stock, times(1))
                .reserve(eq(event), anyString(), anyInt());
    }

    @Test
    void cancellationIsIdempotent() throws Exception {

        Long event = publishedEvent(2);

        Integer id = bookedId(event, 42, 2);

        mockMvc.perform(
                        authenticated(
                                post("/api/bookings/{id}/cancel", id),
                                42
                        )
                )
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("CANCELLED"));

        mockMvc.perform(
                        authenticated(
                                post("/api/bookings/{id}/cancel", id),
                                42
                        )
                )
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("CANCELLED"));
    }

    @Test
    void readsABookingAndAnUnknownOneIs404()
            throws Exception {

        Long event = publishedEvent(10);

        Integer id = bookedId(event, 42, 1);

        mockMvc.perform(
                        authenticated(
                                get("/api/bookings/{id}", id),
                                42
                        )
                )
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.eventId").value(event));

        mockMvc.perform(
                        authenticated(
                                get("/api/bookings/{id}", 987654),
                                42
                        )
                )
                .andExpect(status().isNotFound());

        mockMvc.perform(
                        authenticated(
                                post("/api/bookings/{id}/cancel", 987654),
                                42
                        )
                )
                .andExpect(status().isNotFound());
    }

    @Test
    void customerCannotReadOrCancelAnotherCustomerBooking()
            throws Exception {

        Long event = publishedEvent(10);

        Integer id = bookedId(event, 42, 1);

        mockMvc.perform(
                        authenticated(
                                get("/api/bookings/{id}", id),
                                43
                        )
                )
                .andExpect(status().isForbidden());

        mockMvc.perform(
                        authenticated(
                                post("/api/bookings/{id}/cancel", id),
                                43
                        )
                )
                .andExpect(status().isForbidden());

        mockMvc.perform(
                        authenticated(
                                get("/api/bookings/{id}", id),
                                42
                        )
                )
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("PENDING"));
    }

    @Test
    void listsOnlyAuthenticatedCustomerBookings()
            throws Exception {

        Long event = publishedEvent(10);

        long customer = 7000 + EVENT_IDS.incrementAndGet();

        bookedId(event, customer, 1);

        bookedId(event, customer, 2);

        bookedId(event, customer + 1, 1);

        mockMvc.perform(
                        authenticated(
                                get("/api/bookings"),
                                customer
                        )
                )
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.length()").value(2));

        mockMvc.perform(
                        authenticated(
                                get("/api/bookings")
                                        .param(
                                                "customerId",
                                                String.valueOf(customer + 1)
                                        ),
                                customer
                        )
                )
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.length()").value(2))
                .andExpect(jsonPath("$[0].customerId").value(customer))
                .andExpect(jsonPath("$[1].customerId").value(customer));
    }

    /** TP8: Amina (ADMIN) reads everything and may cancel, but does not book. */
    @Test
    void administratorSeesEveryBookingAndCanCancel() throws Exception {

        Long event = publishedEvent(10);

        Integer first = bookedId(event, 501, 1);
        Integer second = bookedId(event, 502, 1);

        mockMvc.perform(as("admin", get("/api/bookings")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[?(@.id==" + first + ")]").isNotEmpty())
                .andExpect(jsonPath("$[?(@.id==" + second + ")]").isNotEmpty());

        mockMvc.perform(as("admin", get("/api/bookings/{id}", first)))
                .andExpect(status().isOk());

        mockMvc.perform(as("admin", post("/api/bookings/{id}/cancel", first)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("CANCELLED"));

        mockMvc.perform(as("admin", post("/api/bookings"))
                        .header("Idempotency-Key", UUID.randomUUID().toString())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(body(event, 1)))
                .andExpect(status().isForbidden());
    }

    @Test
    void organizerSeesOnlyTheBookingsOfTheirEvents() throws Exception {

        Long own = publishedEvent(10);
        Long foreign = publishedEvent(10);

        Integer visible = bookedId(own, 601, 2);
        Integer hidden = bookedId(foreign, 602, 1);

        EventView ownView = events.get(own);
        when(events.mine("Bearer organizer")).thenReturn(List.of(ownView));

        mockMvc.perform(as("organizer", get("/api/bookings/organizer")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.length()").value(1))
                .andExpect(jsonPath("$[0].id").value(visible));

        mockMvc.perform(as("organizer", get("/api/bookings/{id}", hidden)))
                .andExpect(status().isForbidden());

        mockMvc.perform(authenticated(get("/api/bookings/organizer"), 601))
                .andExpect(status().isForbidden());

        mockMvc.perform(get("/api/bookings/organizer"))
                .andExpect(status().isUnauthorized());
    }
}
