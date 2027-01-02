package com.ticketflow.assistant;

import jakarta.annotation.PreDestroy;
import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.SQLException;
import java.time.Clock;
import java.time.Duration;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Primary;
import org.springframework.scheduling.annotation.EnableScheduling;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import tools.jackson.core.type.TypeReference;
import tools.jackson.databind.json.JsonMapper;

/** Stockage embarqué mono-instance. Un tour représente une question et sa réponse. */
@Component
@Primary
@EnableScheduling
class JdbcConversations implements ConversationStore {
    private static final TypeReference<List<List<Long>>> HISTORY = new TypeReference<>() {};
    private final JsonMapper json = new JsonMapper();
    private final Connection db;
    private final Clock clock;
    private final int turns;
    // Garde uniquement les lectures en cours pour rejeter les réponses tardives après DELETE.
    private record Pending(Snapshot snapshot, long expires) {}
    private final LinkedHashMap<User, Pending> pending = new LinkedHashMap<>();

    JdbcConversations(@Value("${assistant.memory.url:jdbc:h2:file:~/.ticketflow/assistant}") String url,
                      @Value("${ticketflow.assistant.memory-messages:10}") int messages,
                      Clock clock) throws SQLException {
        this.clock = clock;
        turns = Math.max(1, messages / 2);
        db = DriverManager.getConnection(url);
        try (var sql = db.createStatement()) {
            sql.executeUpdate("""
                CREATE TABLE IF NOT EXISTS assistant_context (
                    issuer VARCHAR(512), subject_id VARCHAR(255), event_ids CLOB NOT NULL,
                    expires BIGINT NOT NULL, PRIMARY KEY(issuer, subject_id))
                """);
        }
        purge();
    }

    @Override
    public synchronized Snapshot read(User user) {
        try (var sql = db.prepareStatement("""
                SELECT event_ids, expires FROM assistant_context WHERE issuer=? AND subject_id=? AND expires>?
                """)) {
            sql.setString(1, user.issuer());
            sql.setString(2, user.subject());
            sql.setLong(3, clock.millis());
            try (var rs = sql.executeQuery()) {
                boolean found = rs.next();
                var snapshot = new Snapshot(found ? json.readValue(rs.getString(1), HISTORY) : List.of());
                pending.putLast(user, new Pending(snapshot, found ? rs.getLong(2) : deadline()));
                if (pending.size() > 1000) pending.pollFirstEntry();
                return snapshot;
            }
        } catch (SQLException ex) {
            throw unavailable();
        }
    }

    @Override
    public synchronized void append(User user, Snapshot before, List<Long> ids) {
        var current = pending.get(user);
        if (current == null || current.snapshot() != before || current.expires() <= clock.millis()) return;
        pending.remove(user);
        var history = new ArrayList<>(before.turns());
        history.add(List.copyOf(ids));
        while (history.size() > turns) history.removeFirst();
        try (var sql = db.prepareStatement("""
                MERGE INTO assistant_context KEY(issuer, subject_id) VALUES(?,?,?,?)
                """)) {
            sql.setString(1, user.issuer());
            sql.setString(2, user.subject());
            sql.setString(3, json.writeValueAsString(history));
            sql.setLong(4, deadline());
            sql.executeUpdate();
        } catch (SQLException ex) {
            throw unavailable();
        }
    }

    @Override
    public synchronized void forget(User user) {
        pending.remove(user);
        try (var sql = db.prepareStatement("DELETE FROM assistant_context WHERE issuer=? AND subject_id=?")) {
            sql.setString(1, user.issuer());
            sql.setString(2, user.subject());
            sql.executeUpdate();
        } catch (SQLException ex) {
            throw unavailable();
        }
    }

    private long deadline() { return clock.millis() + Duration.ofMinutes(20).toMillis(); }

    @Scheduled(fixedDelay = 60000)
    synchronized void purge() {
        pending.values().removeIf(entry -> entry.expires() <= clock.millis());
        try (var sql = db.prepareStatement("DELETE FROM assistant_context WHERE expires<=?")) {
            sql.setLong(1, clock.millis());
            sql.executeUpdate();
        } catch (SQLException ex) {
            throw unavailable();
        }
    }

    private AssistantUnavailableException unavailable() {
        return new AssistantUnavailableException(new IllegalStateException("Conversation store unavailable"));
    }

    @PreDestroy
    synchronized void close() throws SQLException { db.close(); }
}
