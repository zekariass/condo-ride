package com.condoride.api.booking.application;

import java.time.Clock;
import java.time.Instant;
import java.util.UUID;

import com.condoride.api.booking.infrastructure.BookingStore;
import com.condoride.api.payment.application.PaymentView;
import com.condoride.api.payment.application.Payments;
import com.condoride.api.payment.application.Payments.Wanted;
import com.condoride.api.platform.money.Money;
import com.condoride.api.platform.web.problem.ApiException;
import com.condoride.api.platform.web.problem.ErrorCode;
import com.condoride.api.ride.application.Rides;
import com.condoride.jooq.booking.tables.records.BookingsRecord;

import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionTemplate;

/** A passenger pays online for a seat that is held. {@link SeatReceipts} books it when the money is there. */
@Service
public class SeatPayments {

	private final BookingStore bookings;

	private final Rides rides;

	private final Payments payments;

	private final TransactionTemplate tx;

	private final Clock clock;

	SeatPayments(BookingStore bookings, Rides rides, Payments payments, TransactionTemplate tx, Clock clock) {
		this.bookings = bookings;
		this.rides = rides;
		this.payments = payments;
		this.tx = tx;
		this.clock = clock;
	}

	/**
	 * Starts the payment, or leads back to the one that was started. After one that failed there can be another, as long
	 * as the seat is held.
	 */
	public PaymentView pay(UUID passengerId, UUID bookingId) {
		UUID rideId = own(passengerId, bookingId).getRideId();
		UUID payment = tx.execute(status -> {
			// As in SeatReceipts#lock.
			bookings.lockPassenger(passengerId);
			rides.lock(rideId);
			BookingsRecord booking = own(passengerId, bookingId);
			BookingStatus now = BookingStatus.valueOf(booking.getStatus());
			if (now == BookingStatus.EXPIRED || now == BookingStatus.HELD && over(booking)) {
				throw new ApiException(ErrorCode.HOLD_EXPIRED);
			}
			if (now != BookingStatus.HELD) {
				throw new ApiException(ErrorCode.BOOKING_NOT_HELD);
			}
			return payments.open(Wanted.ofBooking(bookingId, passengerId,
					new Money(booking.getPassengerPayableMinor(), booking.getCurrency()), booking.getHoldExpiresAt()));
		});
		return payments.begin(payment, passengerId);
	}

	private boolean over(BookingsRecord booking) {
		Instant now = clock.instant();
		return !now.isBefore(booking.getHoldExpiresAt());
	}

	private BookingsRecord own(UUID passengerId, UUID bookingId) {
		return bookings.find(bookingId)
			.filter(booking -> booking.getBookerUserId().equals(passengerId))
			.orElseThrow(() -> new ApiException(ErrorCode.NOT_FOUND));
	}

}
