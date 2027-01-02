package com.ticketflow.eventservice.controllers;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.server.ResponseStatusException;
import com.ticketflow.eventservice.dto.EventRequest;
import com.ticketflow.eventservice.dto.EventResponse;
import com.ticketflow.eventservice.entities.Event;
import com.ticketflow.eventservice.entities.CategorieEvenement;
import com.ticketflow.eventservice.service.EventAvailability;
import java.time.Instant;
import java.math.BigDecimal;
import org.springframework.format.annotation.DateTimeFormat;
import com.ticketflow.eventservice.service.EventService;
import jakarta.validation.Valid;
import java.net.URI;
import java.util.List;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.servlet.support.ServletUriComponentsBuilder;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationToken;

@RestController
@RequestMapping("/api/events")
public class EventController {

    private final EventService service;
    private final EventAvailability availability;

    public EventController(EventService service, EventAvailability availability) {
        this.service = service;
        this.availability = availability;
    }

    @PostMapping
    ResponseEntity<EventResponse> create(
            @Valid @RequestBody EventRequest request,
            @AuthenticationPrincipal Jwt jwt
    ) {
        String issuer = jwt == null ? null : jwt.getClaimAsString("iss");
        String subject = jwt == null ? null : jwt.getSubject();

        if (issuer == null || issuer.isBlank() || subject == null || subject.isBlank()) {
            throw new ResponseStatusException(HttpStatus.UNAUTHORIZED);
        }

        EventResponse created = availability.response(
                service.create(request, issuer, subject, jwt.getClaimAsString("preferred_username")), true);
        URI location = ServletUriComponentsBuilder.fromCurrentRequest()
                .path("/{id}")
                .buildAndExpand(created.id())
                .toUri();

        return ResponseEntity.created(location).body(created);
    }
    @GetMapping("/mine")
    List<EventResponse> mine(JwtAuthenticationToken authentication) {
        Jwt jwt = authentication.getToken();

        // An organizer sees only their own events; an administrator sees all of them.
        List<Event> events = isAdmin(authentication)
                ? service.listAll()
                : service.listOwnedEvents(jwt.getClaimAsString("iss"), jwt.getSubject());

        return availability.responses(events, true);
    }
    @GetMapping("/{id}")
    EventResponse get(@PathVariable Long id) {
        return availability.response(service.getPublished(id), false);
    }

    /** Public catalog: PUBLISHED events only. */
    @GetMapping
    ResponseEntity<List<EventResponse>> list(
            @RequestParam(required = false) String venue,
            @RequestParam(required = false) String keyword,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE_TIME) Instant from,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE_TIME) Instant to,
            @RequestParam(required = false) BigDecimal minPrice,
            @RequestParam(required = false) BigDecimal maxPrice,
            @RequestParam(required = false) CategorieEvenement categorie,
            @RequestParam(required = false) Integer page,
            @RequestParam(required = false) Integer size
    ) {
        if ((from != null && to != null && !from.isBefore(to))
                || (minPrice != null && minPrice.signum() < 0)
                || (maxPrice != null && maxPrice.signum() < 0)
                || (minPrice != null && maxPrice != null && minPrice.compareTo(maxPrice) > 0)) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Filtres invalides");
        }
        if (keyword == null && page == null && size == null && from == null && to == null
                && minPrice == null && maxPrice == null && categorie == null) {
            return ResponseEntity.ok(
                    availability.responses(service.listPublished(venue), false)
            );
        }

        int pageNumber = page == null ? 0 : page;
        int pageSize = size == null ? 20 : size;

        if (pageNumber < 0 || pageSize < 1 || pageSize > 100
                || (long) pageNumber * pageSize > Integer.MAX_VALUE) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Pagination invalide");
        }

        var results = service.searchPublished(venue, keyword, from, to, minPrice, maxPrice, categorie, pageNumber, pageSize);

        return ResponseEntity.ok()
                .header("X-Total-Count", String.valueOf(results.getTotalElements()))
                .body(availability.responses(results.getContent(), false));
    }

    @PutMapping("/{id}")
    EventResponse update(
            @PathVariable Long id,
            @Valid @RequestBody EventRequest request,
            JwtAuthenticationToken authentication
    ) {
        Jwt jwt = authentication.getToken();
        return availability.response(service.update(
                id, request, jwt.getClaimAsString("iss"), jwt.getSubject(), isAdmin(authentication)
        ), true);
    }

    @PostMapping("/{id}/publish")
    EventResponse publish(@PathVariable Long id, JwtAuthenticationToken authentication) {
        Jwt jwt = authentication.getToken();
        return availability.response(service.publish(
                id, jwt.getClaimAsString("iss"), jwt.getSubject(), isAdmin(authentication)
        ), true);
    }

    @PostMapping("/{id}/close")
    EventResponse close(@PathVariable Long id, JwtAuthenticationToken authentication) {
        Jwt jwt = authentication.getToken();
        return availability.response(service.close(
                id, jwt.getClaimAsString("iss"), jwt.getSubject(), isAdmin(authentication)
        ), true);
    }

    private boolean isAdmin(JwtAuthenticationToken authentication) {
        return authentication.getAuthorities().stream()
                .anyMatch(authority -> "ROLE_ADMIN".equals(authority.getAuthority()));
    }
}
