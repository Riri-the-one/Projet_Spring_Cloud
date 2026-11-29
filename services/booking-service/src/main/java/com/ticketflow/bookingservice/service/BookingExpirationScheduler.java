package com.ticketflow.bookingservice.service;

import com.ticketflow.bookingservice.entities.BookingStatus;
import com.ticketflow.bookingservice.repos.BookingRepo;

import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.time.Clock;
import java.time.Instant;
import java.util.List;

@Component
public class BookingExpirationScheduler {

    private static final Logger log =
            LoggerFactory.getLogger(BookingExpirationScheduler.class);

    private final BookingRepo bookingRepo;
    private final BookingExpirationService expirationService;
    private final Clock clock;

    public BookingExpirationScheduler(
            BookingRepo bookingRepo,
            BookingExpirationService expirationService,
            Clock clock
    ) {
        this.bookingRepo = bookingRepo;
        this.expirationService = expirationService;
        this.clock = clock;
    }

    @Scheduled(fixedDelay = 30000)
    public void expireBookings() {

        List<Long> expiredIds =
                bookingRepo.findExpiredBookingIds(
                        BookingStatus.PENDING,
                        Instant.now(clock)
                );

        for (Long bookingId : expiredIds) {

            try {
                expirationService.expireBooking(bookingId);

            } catch (Exception e) {
                log.error(
                        "Failed to expire booking {}", bookingId, e
                );
            }
        }
    }
}