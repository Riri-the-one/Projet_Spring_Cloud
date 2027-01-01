package com.ticketflow.notificationservice.api;
import com.ticketflow.notificationservice.security.CustomerIdentityResolver;
import com.ticketflow.notificationservice.service.NotificationPreferences;
import com.ticketflow.notificationservice.service.NotificationQueries;
import com.ticketflow.notificationservice.service.NotificationStream;
import jakarta.validation.Valid;
import jakarta.validation.constraints.PositiveOrZero;
import java.time.Clock;
import java.time.Duration;
import java.util.*;
import org.springframework.http.MediaType;
import org.springframework.validation.annotation.Validated;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.servlet.mvc.method.annotation.SseEmitter;
@RestController @Validated @RequestMapping("/api/notifications")
public class NotificationController {
    private final NotificationQueries queries;private final NotificationPreferences preferences;private final CustomerIdentityResolver identity;private final NotificationStream stream;private final Clock clock;
    public NotificationController(NotificationQueries queries,NotificationPreferences preferences,CustomerIdentityResolver identity,NotificationStream stream,Clock clock){this.queries=queries;this.preferences=preferences;this.identity=identity;this.stream=stream;this.clock=clock;}
    /** Live stream of the caller's own notifications; it closes when the token expires. */
    @GetMapping(path="/stream",produces=MediaType.TEXT_EVENT_STREAM_VALUE) public SseEmitter stream(){
        var caller=identity.caller();long customerId=identity.customerId(caller);
        long lifetime=Duration.between(clock.instant(),caller.jwt().getExpiresAt()).toMillis();
        return stream.open(customerId,Math.max(lifetime,1000));
    }
    @GetMapping("/me") public List<NotificationQueries.View> mine(@RequestParam(defaultValue="0") @PositiveOrZero int page){return queries.mine(page);}
    @GetMapping("/preferences") public NotificationPreferences.Choice preferences(){return preferences.mine();}
    @PutMapping("/preferences") public NotificationPreferences.Choice change(@Valid @RequestBody NotificationPreferences.Choice choice){return preferences.change(choice);}
    @GetMapping("/{id}") public NotificationQueries.View get(@PathVariable UUID id){return queries.get(id);}
    @GetMapping public List<NotificationQueries.View> all(@RequestParam(defaultValue="0") @PositiveOrZero int page){return queries.all(page);}
    @GetMapping("/quarantine") public List<NotificationQueries.Quarantined> quarantine(@RequestParam(defaultValue="0") @PositiveOrZero int page){return queries.quarantine(page);}
    @PostMapping("/{id}/retry") public NotificationQueries.View retry(@PathVariable UUID id){return queries.retry(id);}
}
