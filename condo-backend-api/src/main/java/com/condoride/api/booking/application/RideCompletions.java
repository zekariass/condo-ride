package com.condoride.api.booking.application;

import java.time.Clock;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.function.Function;
import java.util.function.Predicate;
import java.util.stream.Stream;

import com.condoride.api.booking.application.BookingTypes.CashCollectionStatus;
import com.condoride.api.booking.application.BookingTypes.PaymentStatus;
import com.condoride.api.booking.application.DriverRunViews.CashEligibilityView;
import com.condoride.api.booking.application.DriverRunViews.CommissionStatus;
import com.condoride.api.booking.application.DriverRunViews.Completion;
import com.condoride.api.booking.application.DriverRunViews.Earnings;
import com.condoride.api.booking.application.RideSettlement.Carried;
import com.condoride.api.booking.application.RideSettlement.CompletedRide;
import com.condoride.api.booking.application.RideSettlement.Paid;
import com.condoride.api.booking.application.RideSettlement.Settled;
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
 * Ends a ride together with its bookings and settles it, in one transaction (technical design §8.1). It lives here and
 * not with the rides because it is the bookings that decide whether a ride can end.
 */
@Service
public class RideCompletions {

	private final Rides rides;

	private final RideRuns runs;

	private final BookingStore bookings;

	private final BookingTransitions transitions;

	private final RideSettlement settlement;

	private final RunProperties run;

	private final TransactionTemplate tx;

	private final Clock clock;

	RideCompletions(Rides rides, RideRuns runs, BookingStore bookings, BookingTransitions transitions,
			RideSettlement settlement, RunProperties run, TransactionTemplate tx, Clock clock) {
		this.rides = rides;
		this.runs = runs;
		this.bookings = bookings;
		this.transitions = transitions;
		this.settlement = settlement;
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
			// Last, because it locks what the driver's other rides need as well.
			return settled(ride, at);
		});
	}

	/** Neither on board nor a no-show, or on board without a word about the cash. */
	private static boolean unresolved(BookingsRecord booking) {
		return is(BookingStatus.CONFIRMED).test(booking)
				|| is(BookingStatus.BOARDED).test(booking) && cashIs(CashCollectionStatus.PENDING).test(booking);
	}

	private Completion settled(Ride ride, Instant at) {
		List<BookingsRecord> ended = bookings.onRide(ride.id(), Set.of(BookingStatus.COMPLETED, BookingStatus.NO_SHOW));
		List<BookingsRecord> away = Stream
			.concat(ended.stream().filter(is(BookingStatus.NO_SHOW)), bookings.cancelledWithFee(ride.id()).stream())
			.filter(booking -> !BookingTransitions.kept(booking).isZero())
			.toList();
		List<Carried> carried = ended.stream()
			.filter(is(BookingStatus.COMPLETED))
			.map(booking -> new Carried(booking.getId(), booking.getSeats(), paid(booking),
					new Money(booking.getFareTotalMinor(), booking.getCurrency()),
					new Money(booking.getPickupSurchargeMinor(), booking.getCurrency()),
					new Money(booking.getCommissionMinor(), booking.getCurrency())))
			.toList();
		List<Carried> paying = Stream.concat(carried.stream(), away.stream().map(RideCompletions::kept)).toList();
		Settled settled = settlement
			.settle(new CompletedRide(ride.id(), ride.driverId(), at, ride.seatsTotal(), paying));
		Money cash = sum(paying, booking -> booking.paid() == Paid.CASH, Carried::fare);
		Money digital = sum(paying, booking -> booking.paid().online(), Carried::fare);
		Money commission = sum(paying, booking -> booking.paid() != Paid.NOT_PAID, Carried::commission);
		Money surcharges = sum(paying, booking -> booking.paid() != Paid.NOT_PAID, Carried::pickupSurcharge);
		Money due = commission.minus(settled.waived());
		return new Completion(ride.id(), RideStatus.COMPLETED, at, carried.stream().mapToInt(Carried::seats).sum(),
				ended.stream().filter(is(BookingStatus.NO_SHOW)).mapToInt(BookingsRecord::getSeats).sum(),
				new Earnings(cash, digital, surcharges, due, cash.plus(digital).plus(surcharges).minus(due)),
				new CommissionStatus(settled.waived(), settled.owedForThisRide(), settled.paidFromEarnings(),
						settled.paidFromPrepaid(), settled.totalOwed(),
						CashEligibilityView.of(settled.standing())));
	}

	/** A no-show pays like somebody who came; the fee of a late cancellation is the driver's, without commission. */
	private static Carried kept(BookingsRecord booking) {
		Money kept = BookingTransitions.kept(booking);
		boolean noShow = is(BookingStatus.NO_SHOW).test(booking);
		Money nothing = Money.zero(booking.getCurrency());
		return new Carried(booking.getId(), booking.getSeats(), Paid.DIGITAL_KEPT,
				noShow ? new Money(booking.getFareTotalMinor(), booking.getCurrency()) : kept,
				noShow ? new Money(booking.getPickupSurchargeMinor(), booking.getCurrency()) : nothing,
				noShow ? new Money(booking.getCommissionMinor(), booking.getCurrency()) : nothing);
	}

	private static Paid paid(BookingsRecord booking) {
		if (cashIs(CashCollectionStatus.COLLECTED).test(booking)) {
			return Paid.CASH;
		}
		return PaymentStatus.PAID.name().equals(booking.getPaymentStatus()) ? Paid.DIGITAL : Paid.NOT_PAID;
	}

	private static Predicate<BookingsRecord> is(BookingStatus status) {
		return booking -> status.name().equals(booking.getStatus());
	}

	private static Predicate<BookingsRecord> cashIs(CashCollectionStatus status) {
		return booking -> status.name().equals(booking.getCashCollectionStatus());
	}

	/** Every fare is in ETB; {@link Money#plus} would refuse anything else. */
	private static Money sum(List<Carried> bookings, Predicate<Carried> which, Function<Carried, Money> amount) {
		return bookings.stream().filter(which).map(amount).reduce(Money.etb(0), Money::plus);
	}

}
