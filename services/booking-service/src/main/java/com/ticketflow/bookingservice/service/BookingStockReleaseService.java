package com.ticketflow.bookingservice.service;

import com.ticketflow.bookingservice.clients.EventStockClient;
import com.ticketflow.bookingservice.entities.Booking;
import com.ticketflow.bookingservice.entities.BookingStatus;
import com.ticketflow.bookingservice.repos.BookingRepo;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class BookingStockReleaseService {

    private final BookingRepo bookingRepo;
    private final EventStockClient stockClient;

    public BookingStockReleaseService(
            BookingRepo bookingRepo,
            EventStockClient stockClient
    ) {
        this.bookingRepo = bookingRepo;
        this.stockClient = stockClient;
    }

    @Transactional
    public void releaseBooking(Long bookingId) {

        Booking booking = bookingRepo
                .findByIdForUpdate(bookingId)
                .orElse(null);

        if (booking == null
                || !booking.isReleasePending()) {
            return;
        }

        if (booking.getStatus() != BookingStatus.CANCELLED
                && booking.getStatus() != BookingStatus.EXPIRED) {
            return;
        }

        if (booking.getHoldRequestId() == null) {
            return;
        }

        stockClient.release(
                booking.getEventId(),
                booking.getHoldRequestId()
        );

        booking.markReleased();

        bookingRepo.save(booking);
    }
}