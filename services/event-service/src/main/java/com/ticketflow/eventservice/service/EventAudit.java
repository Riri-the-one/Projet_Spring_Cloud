package com.ticketflow.eventservice.service;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;

/** Append-only history in the event database, in the same transaction as the action. */
@Component
public class EventAudit {
    private final JdbcTemplate jdbc;

    public EventAudit(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    public void record(Long eventId, String action, String issuer, String subject) {
        jdbc.update("""
                INSERT INTO event_audit (event_id, action, actor_issuer, actor_subject)
                VALUES (?, ?, ?, ?)
                """, eventId, action, issuer, subject);
    }
}
