package com.ticketflow.assistant;

import static org.assertj.core.api.Assertions.assertThat;
import java.nio.file.Path;
import java.time.*;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class JdbcConversationsTest {
    @Test void isolatedDurableBoundedAndErasable(@TempDir Path dir) throws Exception {
        var url = "jdbc:h2:file:" + dir.resolve("memory");
        var clock = Clock.fixed(Instant.EPOCH, ZoneOffset.UTC);
        var alice = new ConversationStore.User("issuer", "alice");
        var bob = new ConversationStore.User("issuer", "bob");
        var db = new JdbcConversations(url, 10, clock);
        for (long i=1; i<=6; i++) db.append(alice, db.read(alice), List.of(i));
        db.append(bob, db.read(bob), List.of(99L));
        db.close();

        db = new JdbcConversations(url, 10, clock);
        var old = db.read(alice);
        assertThat(old.turns()).hasSize(5).first().isEqualTo(List.of(2L));
        assertThat(db.read(new ConversationStore.User("other","alice")).turns()).isEmpty();
        db.forget(alice);
        db.append(alice, old, List.of(98L));
        assertThat(db.read(alice).turns()).isEmpty();
        assertThat(db.read(bob).turns()).containsExactly(List.of(99L));
        db.close();

        db = new JdbcConversations(url, 10, Clock.offset(clock, Duration.ofMinutes(20)));
        assertThat(db.read(bob).turns()).isEmpty();
        db.close();
    }
}
