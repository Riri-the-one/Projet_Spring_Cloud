package com.ticketflow.bookingservice.entities;

import com.ticketflow.bookingservice.exceptions.BookingRuleException;

import java.math.BigDecimal;
import java.time.Instant;

import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.*;

class BookingTest {

    private static Booking booking(int quantity) {

        return new Booking(
                1L,
                "Jazz night",
                42L,
                quantity,
                new BigDecimal("150.00"),
                Instant.now()
        );
    }

    @Test
    void startsPendingAndComputesTheTotal() {

        Booking b = booking(3);

        assertThat(b.getStatus())
                .isEqualTo(BookingStatus.PENDING);

        assertThat(b.getTotalPrice())
                .isEqualByComparingTo("450.00");
    }

    @Test
    void cancellationIsIdempotent() {

        Booking b = booking(1);

        b.prepareReservation("key-1", "hold-1");

        b.activate();

        b.cancel();

        assertThat(b.getStatus())
                .isEqualTo(BookingStatus.CANCELLED);

        assertThat(b.isReleasePending()).isTrue();

        assertThatCode(b::cancel)
                .doesNotThrowAnyException();

        assertThat(b.getStatus())
                .isEqualTo(BookingStatus.CANCELLED);
    }

    @Test
    void refusesAnEmptyBooking() {

        assertThatThrownBy(() -> booking(0))
                .isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void checksWhichStatusesHoldSeats() {

        assertThat(BookingStatus.PENDING.holdsSeats())
                .isTrue();

        assertThat(BookingStatus.CONFIRMED.holdsSeats())
                .isTrue();

        assertThat(BookingStatus.CANCELLED.holdsSeats())
                .isFalse();

        assertThat(BookingStatus.EXPIRED.holdsSeats())
                .isFalse();
    }

    @Test
    void reservationCanBeActivated() {

        Booking b = booking(2);

        b.prepareReservation("key-2", "hold-2");

        assertThat(b.getStatus())
                .isEqualTo(BookingStatus.RESERVING);

        b.activate();

        assertThat(b.getStatus())
                .isEqualTo(BookingStatus.PENDING);
    }

    @Test
    void confirmationIsIdempotent() {

        Booking b = booking(2);

        assertThat(b.confirm()).isTrue();

        assertThat(b.confirm()).isFalse();

        assertThat(b.getStatus())
                .isEqualTo(BookingStatus.CONFIRMED);
    }

    @Test
    void cannotCancelAConfirmedBooking() {

        Booking b = booking(1);

        b.confirm();

        assertThatThrownBy(b::cancel)
                .isInstanceOf(BookingRuleException.class);

        assertThat(b.getStatus())
                .isEqualTo(BookingStatus.CONFIRMED);
    }

    @Test
    void expiredBookingRequiresStockRelease() {

        Booking b = booking(2);

        b.prepareReservation("key-3", "hold-3");

        b.activate();

        Instant expiration = b.getExpiresAt();

        assertThat(b.expire(expiration.minusSeconds(1)))
                .isFalse();

        assertThat(b.expire(expiration))
                .isTrue();

        assertThat(b.getStatus())
                .isEqualTo(BookingStatus.EXPIRED);

        assertThat(b.isReleasePending()).isTrue();

        assertThat(b.confirm()).isFalse();

        b.markReleased();

        assertThat(b.isReleasePending()).isFalse();
    }

    @Test
    void confirmedBookingDoesNotExpire() {

        Booking b = booking(1);

        b.confirm();

        assertThat(b.expire(b.getExpiresAt().plusSeconds(1)))
                .isFalse();

        assertThat(b.getStatus())
                .isEqualTo(BookingStatus.CONFIRMED);
    }
}