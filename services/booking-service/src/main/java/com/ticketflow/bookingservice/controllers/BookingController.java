package com.ticketflow.bookingservice.controllers;

import com.ticketflow.bookingservice.clients.CustomerClient;
import com.ticketflow.bookingservice.dto.BookingRequest;
import com.ticketflow.bookingservice.dto.BookingResponse;
import com.ticketflow.bookingservice.entities.Booking;
import com.ticketflow.bookingservice.exceptions.ResourceNotFoundException;
import com.ticketflow.bookingservice.service.BookingService;

import jakarta.validation.Valid;

import java.net.URI;
import java.util.List;

import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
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
            @AuthenticationPrincipal Jwt jwt
    ) {

        return service.list(resolveCustomer(jwt))
                .stream()
                .map(BookingResponse::from)
                .toList();
    }

    @GetMapping("/{id}")
    BookingResponse get(
            @AuthenticationPrincipal Jwt jwt,
            @PathVariable Long id
    ) {

        return BookingResponse.from(
                requireOwner(
                        id,
                        resolveCustomer(jwt)
                )
        );
    }

    @PostMapping("/{id}/cancel")
    BookingResponse cancel(
            @AuthenticationPrincipal Jwt jwt,
            @PathVariable Long id
    ) {

        requireOwner(
                id,
                resolveCustomer(jwt)
        );

        return BookingResponse.from(
                service.cancel(id)
        );
    }

    private Long resolveCustomer(Jwt jwt) {

        return customerClient.resolveCustomerId(
                jwt.getTokenValue()
        );
    }

    private Booking requireOwner(
            Long bookingId,
            Long customerId
    ) {

        Booking booking = service.get(bookingId);

        if (!booking.getCustomerId().equals(customerId)) {

            throw new ResourceNotFoundException(
                    "Booking not found"
            );
        }

        return booking;
    }
}