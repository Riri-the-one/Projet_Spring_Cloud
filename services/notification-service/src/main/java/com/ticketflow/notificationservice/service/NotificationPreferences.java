package com.ticketflow.notificationservice.service;

import com.ticketflow.notificationservice.domain.NotificationPreference;
import com.ticketflow.notificationservice.repo.PreferenceRepo;
import com.ticketflow.notificationservice.security.CustomerIdentityResolver;
import jakarta.validation.constraints.NotNull;
import java.time.Clock;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.stereotype.Service;

/** Preferences of the authenticated customer; the customer ID always comes from the JWT. */
@Service
public class NotificationPreferences {

    /** Both fields are required, so that an incomplete request never changes a choice silently. */
    public record Choice(@NotNull Boolean cancellations, @NotNull Boolean live) {}

    private final PreferenceRepo repo;
    private final CustomerIdentityResolver identity;
    private final Clock clock;

    public NotificationPreferences(PreferenceRepo repo, CustomerIdentityResolver identity, Clock clock) {
        this.repo = repo;
        this.identity = identity;
        this.clock = clock;
    }

    public Choice mine() {
        var preference = of(identity.customerId(identity.caller()));
        return new Choice(preference.isCancellations(), preference.isLive());
    }

    public Choice change(Choice choice) {
        var preference = new NotificationPreference(identity.customerId(identity.caller()),
                choice.cancellations(), choice.live(), clock.instant());
        try {
            repo.save(preference);
        } catch (DataIntegrityViolationException simultaneousFirstChoice) {
            repo.save(preference); // The row now exists: this is an update.
        }
        return choice;
    }

    NotificationPreference of(long customerId) {
        return repo.findById(customerId)
                .orElseGet(() -> new NotificationPreference(customerId, true, true, clock.instant()));
    }
}
