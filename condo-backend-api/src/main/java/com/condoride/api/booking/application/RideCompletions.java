package com.condoride.api.booking.application;

import java.time.Clock;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.function.Predicate;
import java.util.function.ToLongFunction;

import com.condoride.api.booking.application.BookingTypes.CashCollectionStatus;
import com.condoride.api.booking.application.BookingTypes.PaymentStatus;
import com.condoride.api.booking.application.DriverRunViews.Completion;
import com.condoride.api.booking.application.DriverRunViews.Earnings;
import com.condoride.api.booking.infrastructure.BookingStore;
import com.condoride.api.platform.money.Money;
import com.condoride.api.platform.web.problem.ApiException;
import com.condoride.api.platform.web.problem.ErrorCode;
import com.condoride.api.ride.application.RideRuns;
import com.condoride.api.ride.application.RideStatus;
import com.condoride.api.ride.application.Rides;
import com.condoride.api.ride.application.Rides.Ride;
import com.condoride.jooq.booking.tables.records.BookingsRecord;

import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * Ends a ride together with its bookings, in one transaction (technical design §8.1). It lives here and not with the
 * rides because it is the bookings that decide whether a ride can end.
 */
@Service
public class RideCompletions {

	private final Rides rides;

	private final RideRuns runs;

	private final BookingStore bookings;

	private final BookingTransitions transitions;

	private final RunProperties run;

	private final TransactionTemplate tx;

	private final Clock clock;

	RideCompletions(Rides rides, RideRuns runs, BookingStore bookings, BookingTransitions transitions,
			RunProperties run, TransactionTemplate tx, Clock clock) {
		this.rides = rides;
		this.runs = runs;
		this.bookings = bookings;
		this.transitions = transitions;
		this.run = run;
		this.tx = tx;
		this.clock = clock;
	}

	/** @param recordedAt by the driver's phone, or {@code null}; an impossible time is replaced by the server's */
	public Completion complete(UUID driverId, UUID rideId, Instant recordedAt) {
		return tx.execute(status -> {
			Ride ride = DriversRide.of(rides.lock(rideId), driverId);
			if (ride.status() != RideStatus.IN_PROGRESS) {
				throw new ApiException(ErrorCode.INVALID_STATE, "problem.booking.rideNotUnderWay");
			}
			Instant now = clock.instant().truncatedTo(ChronoUnit.MICROS);
			// A phone with a wrong clock must still be able to end its ride.
			Instant at = recordedAt != null && run.plausible(recordedAt, ride.departureAt(), now)
					? recordedAt.truncatedTo(ChronoUnit.MICROS) : now;
			List<BookingsRecord> active = bookings.activeOn(rideId);
			List<UUID> open = active.stream().filter(RideCompletions::unresolved).map(BookingsRecord::getId).toList();
			if (!open.isEmpty()) {
				throw new ApiException(ErrorCode.BOOKINGS_UNRESOLVED, null, null, Map.of("bookingIds", open));
			}
			for (BookingsRecord booking : active) {
				if (is(BookingStatus.BOARDED).test(booking)) {
					transitions.dropOff(booking, driverId, "RIDE_COMPLETED", at, now);
				}
				else {
					transitions.expire(booking, "RIDE_COMPLETED", now);
				}
			}
			runs.complete(rideId, driverId, at);
			return summary(rideId, at);
		});
	}

	/** Neither on board nor a no-show, or on board without a word about the cash. */
	private static boolean unresolved(BookingsRecord booking) {
		return is(BookingStatus.CONFIRMED).test(booking)
				|| is(BookingStatus.BOARDED).test(booking) && cashIs(CashCollectionStatus.PENDING).test(booking);
	}

	private Completion summary(UUID rideId, Instant at) {
		List<BookingsRecord> ended = bookings.onRide(rideId, Set.of(BookingStatus.COMPLETED, BookingStatus.NO_SHOW));
		List<BookingsRecord> carried = ended.stream().filter(is(BookingStatus.COMPLETED)).toList();
		Predicate<BookingsRecord> paidInCash = cashIs(CashCollectionStatus.COLLECTED);
		Predicate<BookingsRecord> paidDigitally = booking -> PaymentStatus.PAID.name().equals(booking.getPaymentStatus());
		Money cash = sum(carried, paidInCash, BookingsRecord::getFareTotalMinor);
		Money digital = sum(carried, paidDigitally, BookingsRecord::getFareTotalMinor);
		Money commission = sum(carried, paidInCash.or(paidDigitally), BookingsRecord::getCommissionMinor);
		return new Completion(rideId, RideStatus.COMPLETED, at, seats(carried),
				seats(ended.stream().filter(is(BookingStatus.NO_SHOW)).toList()),
				new Earnings(cash, digital, commission, cash.plus(digital).minus(commission)));
	}

	private static Predicate<BookingsRecord> is(BookingStatus status) {
		return booking -> status.name().equals(booking.getStatus());
	}

	private static Predicate<BookingsRecord> cashIs(CashCollectionStatus status) {
		return booking -> status.name().equals(booking.getCashCollectionStatus());
	}

	private static int seats(List<BookingsRecord> bookings) {
		return bookings.stream().mapToInt(BookingsRecord::getSeats).sum();
	}

	/** Every fare is in ETB; {@link Money#plus} would refuse anything else. */
	private static Money sum(List<BookingsRecord> bookings, Predicate<BookingsRecord> which,
			ToLongFunction<BookingsRecord> amount) {
		return bookings.stream()
			.filter(which)
			.map(booking -> new Money(amount.applyAsLong(booking), booking.getCurrency()))
			.reduce(Money.etb(0), Money::plus);
	}

}
