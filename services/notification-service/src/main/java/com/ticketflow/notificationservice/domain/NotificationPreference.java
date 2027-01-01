package com.ticketflow.notificationservice.domain;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import java.time.Instant;

/** Optional notifications chosen by one customer. No row: everything is enabled. */
@Entity
@Table(name = "notification_preferences")
public class NotificationPreference {
    @Id private Long customerId;
    /** Messages about cancelled bookings. Confirmations and refused payments are always sent. */
    @Column(nullable = false) private boolean cancellations = true;
    /** Live push to the bell. Without it, messages are only found in the history. */
    @Column(nullable = false) private boolean live = true;
    @Column(nullable = false) private Instant updatedAt;

    protected NotificationPreference() {}

    public NotificationPreference(long customerId, boolean cancellations, boolean live, Instant now) {
        this.customerId = customerId;
        this.cancellations = cancellations;
        this.live = live;
        this.updatedAt = now;
    }

    public boolean accepts(NotificationCommand.Kind kind) {
        return kind != NotificationCommand.Kind.CANCELLATION || cancellations;
    }

    public boolean isCancellations() { return cancellations; }
    public boolean isLive() { return live; }
}
