
package com.ticketflow.eventservice.dto;

import com.fasterxml.jackson.annotation.JsonInclude;
import com.ticketflow.eventservice.entities.CategorieEvenement;
import com.ticketflow.eventservice.entities.Event;
import com.ticketflow.eventservice.entities.EventStatus;

import java.math.BigDecimal;
import java.time.Instant;

public record EventResponse(
        Long id,
        String title,
        String description,
        String venue,
        Instant startsAt,
        BigDecimal price,
        int capacity,
        int remainingSeats,
        EventStatus status,
        Instant createdAt,
        CategorieEvenement categorie,
        @JsonInclude(JsonInclude.Include.NON_NULL) String organizer
) {

    /** Public view: the organizer is not disclosed. */
    public static EventResponse from(Event e, int remainingSeats) {
        return of(e, null, remainingSeats);
    }

    /** View of the organizer area: also tells who owns the event. */
    public static EventResponse managed(Event e, int remainingSeats) {
        return of(e, e.getOwnerName(), remainingSeats);
    }

    private static EventResponse of(Event e, String organizer, int remainingSeats) {
        return new EventResponse(
                e.getId(),
                e.getTitle(),
                e.getDescription(),
                e.getVenue(),
                e.getStartsAt(),
                e.getPrice(),
                e.getCapacity(),
                remainingSeats,
                e.getStatus(),
                e.getCreatedAt(),
                e.getCategorie(),
                organizer
        );
    }
}
