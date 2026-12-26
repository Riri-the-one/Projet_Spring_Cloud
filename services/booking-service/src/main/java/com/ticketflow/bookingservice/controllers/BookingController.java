package com.ticketflow.bookingservice.controllers;

import com.ticketflow.bookingservice.clients.CustomerClient;
import com.ticketflow.bookingservice.dto.BookingRequest;
import com.ticketflow.bookingservice.dto.BookingResponse;
import com.ticketflow.bookingservice.entities.Booking;
import com.ticketflow.bookingservice.service.BookingService;

import jakarta.validation.Valid;

import java.net.URI;
import java.util.List;

import org.springframework.http.ResponseEntity;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationToken;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.servlet.support.ServletUriComponentsBuilder;

@RestController
@RequestMapping("/api/bookings")
public class BookingController {

    private final BookingService service;
    private final CustomerClient customerClient;

    public BookingController(
            BookingService service,
            CustomerClient customerClient
    ) {

        this.service = service;
        this.customerClient = customerClient;
    }

    @PostMapping
    ResponseEntity<BookingResponse> create(

            @AuthenticationPrincipal Jwt jwt,

            @RequestHeader("Idempotency-Key")
            String idempotencyKey,

            @Valid @RequestBody
            BookingRequest request
    ) {

        Long customerId = resolveCustomer(jwt);

        BookingResponse created = BookingResponse.from(
                service.book(
                        request.eventId(),
                        customerId,
                        request.quantity(),
                        idempotencyKey
                )
        );

        URI location = ServletUriComponentsBuilder
                .fromCurrentRequest()
                .path("/{id}")
                .buildAndExpand(created.id())
                .toUri();

        return ResponseEntity
                .created(location)
                .body(created);
    }

    @GetMapping
    List<BookingResponse> list(
            JwtAuthenticationToken authentication
    ) {

        List<Booking> visible = isAdmin(authentication)
                ? service.listAll()
                : service.list(resolveCustomer(authentication.getToken()));

        return visible
                .stream()
                .map(BookingResponse::from)
                .toList();
    }

    /** Bookings received by the events of the organizer (every event for an administrator). */
    @GetMapping("/organizer")
    List<BookingResponse> managed(
            @AuthenticationPrincipal Jwt jwt
    ) {

        return service.listManaged(jwt.getTokenValue())
                .stream()
                .map(BookingResponse::from)
                .toList();
    }

    @GetMapping("/{id}")
    BookingResponse get(
            JwtAuthenticationToken authentication,
            @PathVariable Long id
    ) {

        return BookingResponse.from(
                requireAccess(id, authentication)
        );
    }

    @PostMapping("/{id}/cancel")
    BookingResponse cancel(
            JwtAuthenticationToken authentication,
            @PathVariable Long id
    ) {

        requireAccess(id, authentication);

        return BookingResponse.from(
                service.cancel(id)
        );
    }

    private Long resolveCustomer(Jwt jwt) {

        return customerClient.resolveCustomerId(
                jwt.getTokenValue()
        );
    }

    /** 404 for an unknown booking, 403 when it belongs to another customer (TP8). */
    private Booking requireAccess(
            Long bookingId,
            JwtAuthenticationToken authentication
    ) {

        Booking booking = service.get(bookingId);

        if (!isAdmin(authentication)
                && !booking.getCustomerId().equals(
                resolveCustomer(authentication.getToken()))) {

            throw new AccessDeniedException(
                    "This booking belongs to another customer"
            );
        }

        return booking;
    }

    private boolean isAdmin(JwtAuthenticationToken authentication) {

        return authentication.getAuthorities()
                .stream()
                .anyMatch(role ->
                        "ROLE_ADMIN".equals(role.getAuthority()));
    }
}