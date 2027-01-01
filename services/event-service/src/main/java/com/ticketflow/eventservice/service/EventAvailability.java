package com.ticketflow.eventservice.service;

import com.ticketflow.eventservice.dto.EventResponse;
import com.ticketflow.eventservice.entities.Event;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.stereotype.Service;

/** Read the same ACTIVE holds used by the write-side stock check, never a duplicate counter. */
@Service
public class EventAvailability {
    private final NamedParameterJdbcTemplate jdbc;

    public EventAvailability(NamedParameterJdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    public List<EventResponse> responses(List<Event> events, boolean managed) {
        if (events.isEmpty()) return List.of();
        Map<Long, Long> held = new HashMap<>();
        // One grouped query for a page, not one request per event.
        jdbc.query("""
                SELECT event_id, SUM(quantity) AS held
                FROM event_seat_holds
                WHERE status = 'ACTIVE' AND event_id IN (:ids)
                GROUP BY event_id
                """, Map.of("ids", events.stream().map(Event::getId).toList()), row -> {
                    held.put(row.getLong("event_id"), row.getLong("held"));
                });
        return events.stream().map(event -> {
            int remaining = (int) Math.max(0, event.getCapacity() - held.getOrDefault(event.getId(), 0L));
            return managed ? EventResponse.managed(event, remaining) : EventResponse.from(event, remaining);
        }).toList();
    }

    public EventResponse response(Event event, boolean managed) {
        return responses(List.of(event), managed).getFirst();
    }
}
