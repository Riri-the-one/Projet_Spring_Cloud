package com.ticketflow.bookingservice.clients;

import org.springframework.cloud.openfeign.FeignClient;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestHeader;

import java.util.List;

/**
 * Declarative HTTP client: Spring generates the implementation. "event-service" is the Eureka name
 * (load-balanced); the optional url overrides it and bypasses Eureka.
 */
@FeignClient(name = "event-service", url = "${ticketflow.clients.event-service.url:}")
public interface EventClient {

    @GetMapping("/api/events/{id}")
    EventView get(@PathVariable("id") Long id);

    /** Events the caller may manage: the caller's token is forwarded, event-service decides. */
    @GetMapping("/api/events/mine")
    List<EventView> mine(@RequestHeader("Authorization") String authorization);
}
