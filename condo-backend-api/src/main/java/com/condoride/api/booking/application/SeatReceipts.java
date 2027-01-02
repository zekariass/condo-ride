package com.condoride.api.booking.application;

import java.time.Clock;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.Set;
import java.util.UUID;

import com.condoride.api.booking.infrastructure.BookingStore;
import com.condoride.api.payment.application.PaymentCodes.Purpose;
import com.condoride.api.payment.application.PaymentCodes.RefundReason;
import com.condoride.api.payment.application.PaymentReceiver;
import com.condoride.api.platform.web.problem.ApiException;
import com.condoride.api.ride.application.RideStatus;
import com.condoride.api.ride.application.Rides;
import com.condoride.api.ride.application.Rides.Ride;
import com.condoride.jooq.booking.tables.records.BookingsRecord;

import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

/**
 * What becomes of a booking when the provider has confirmed the money (technical design §8.2): the held seat is booked.
 * Money that comes after the seat was given up books it all the same if it can still be booked, and goes back if not.
 */
@Component
class SeatReceipts implements PaymentReceiver {

	private final BookingStore bookings;

	private final Rides rides;

	private final Bookability bookability;

	private final BlockPickups blocks;

	private final BookingTransitions transitions;

	private final OnlineFares fares;

	private final Clock clock;

	SeatReceipts(BookingStore bookings, Rides rides, Bookability bookability, BlockPickups blocks,
			BookingTransitions transitions, OnlineFares fares, Clock clock) {
		this.bookings = bookings;
		this.rides = rides;
		this.bookability = bookability;
		this.blocks = blocks;
		this.transitions = transitions;
		this.fares = fares;
		this.clock = clock;
	}

	@Override
	public Set<Purpose> purposes() {
		return Set.of(Purpose.BOOKING);
	}

	/** In the order of every booking: the passenger, then the ride. */
	@Override
	@Transactional(propagation = Propagation.MANDATORY)
	public void lock(UUID payerId, UUID subjectId) {
		bookings.lockPassenger(payerId);
		rides.lock(bookings.find(subjectId).orElseThrow().getRideId());
	}

	@Override
	@Transactional(propagation = Propagation.MANDATORY)
	public void received(ReceivedPayment payment) {
		BookingsRecord booking = bookings.find(payment.subjectId()).orElseThrow();
		Instant now = clock.instant().truncatedTo(ChronoUnit.MICROS);
		fares.received(booking.getId(), payment);
		switch (BookingStatus.valueOf(booking.getStatus())) {
			case HELD -> transitions.paid(booking, payment.id(), now);
			case EXPIRED -> {
				if (stillPossible(booking, now)) {
					transitions.paidLate(booking, payment.id(), now);
				}
				else {
					transitions.giveBack(booking, payment.id(), payment.amount(), RefundReason.PAID_TOO_LATE, now);
				}
			}
			case CANCELLED, REJECTED, PENDING_DRIVER_APPROVAL -> transitions.giveBack(booking, payment.id(),
					payment.amount(), booking.getPaymentId() == null ? RefundReason.PAID_TOO_LATE : RefundReason.PAID_TWICE,
					now);
			case CONFIRMED, BOARDED, COMPLETED, NO_SHOW -> transitions.giveBack(booking, payment.id(), payment.amount(),
					RefundReason.PAID_TWICE, now);
		}
	}

	/** By the rules for a new booking, except that the price stays. On a ride on its way the vehicle may be past. */
	private boolean stillPossible(BookingsRecord booking, Instant now) {
		Ride ride = rides.find(booking.getRideId()).orElseThrow();
		if (!RideStatus.NOT_STARTED.contains(ride.status())) {
			return false;
		}
		try {
			bookability.requireNoOtherBooking(ride, booking.getBookerUserId());
			Bookability.Trip trip = bookability.check(ride, booking.getBookerUserId(), booking.getPickupPlaceId(),
					booking.getDropoffPlaceId(), null, now);
			if (booking.getBlockLabel() != null) {
				trip = trip.fromBlock(blocks
					.require(ride, booking.getPickupPlaceId(), BookingAssembler.block(booking))
					.detour());
			}
			bookability.requireFreeTime(trip, booking.getBookerUserId());
			bookability.requireSeats(trip, booking.getSeats());
			return true;
		}
		catch (ApiException refused) {
			return false;
		}
	}

}
