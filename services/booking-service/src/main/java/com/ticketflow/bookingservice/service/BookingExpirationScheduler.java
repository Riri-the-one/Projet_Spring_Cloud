package com.ticketflow.bookingservice.service;

import com.ticketflow.bookingservice.entities.BookingStatus;
import com.ticketflow.bookingservice.repos.BookingRepo;

import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.time.Clock;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;

@Component
public class BookingExpirationScheduler {

    private static final Logger log =
            LoggerFactory.getLogger(
                    BookingExpirationScheduler.class
            );

    private final BookingRepo bookingRepo;
    private final BookingExpirationService expirationService;
    private final BookingStockReleaseService releaseService;
    private final Clock clock;

    public BookingExpirationScheduler(
            BookingRepo bookingRepo,
            BookingExpirationService expirationService,
            BookingStockReleaseService releaseService,
            Clock clock
    ) {
        this.bookingRepo = bookingRepo;
        this.expirationService = expirationService;
        this.releaseService = releaseService;
        this.clock = clock;
    }

    @Scheduled(fixedDelay = 30000)
    public void expireBookings() {

        Instant now = Instant.now(clock);

        List<Long> expiredIds = new ArrayList<>(
                bookingRepo.findExpiredBookingIds(
                        BookingStatus.PENDING,
                        now
                )
        );

        expiredIds.addAll(
                bookingRepo.findExpiredBookingIds(
                        BookingStatus.RESERVING,
                        now
                )
        );

        for (Long bookingId : expiredIds) {

            try {

                expirationService.expireBooking(
                        bookingId
                );

            } catch (Exception ex) {

                log.error(
                        "Failed to expire booking {}",
                        bookingId,
                        ex
                );
            }
        }
    }

    @Scheduled(fixedDelay = 5000)
    public void releaseSeats() {

        List<Long> pendingIds =
                bookingRepo.findPendingReleaseIds();

        for (Long bookingId : pendingIds) {

            try {

                releaseService.releaseBooking(
                        bookingId
                );

            } catch (Exception ex) {

                log.warn(
                        "Stock release will be retried for booking {}",
                        bookingId
                );
            }
        }
    }
}