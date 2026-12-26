package com.condoride.api.demand.application;

import java.util.Collection;
import java.util.Comparator;
import java.util.Map;
import java.util.UUID;
import java.util.function.BinaryOperator;
import java.util.function.Function;
import java.util.stream.Collectors;

import com.condoride.api.booking.application.RideBookings.Confirmed;
import com.condoride.api.demand.application.OfferedSections.Offered;
import com.condoride.api.demand.application.WalkableStops.Ends;
import com.condoride.api.ride.application.RideSearch.Offer;
import com.condoride.api.ride.application.RideTypes.DepartureCommitment;

/**
 * A ride on its best pair of stops for somebody.
 *
 * @param originWalk approximate metres to the pickup; {@code destinationWalk} from the drop-off
 * @param confirmed {@code null} without bookings, or when nobody asked for them
 */
record Match(Offered offered, int originWalk, int destinationWalk, Confirmed confirmed) {

	/** The least walking, then the earliest. */
	private static final Comparator<Match> BEST_SECTION = Comparator.comparingInt(Match::walk)
		.thenComparing(match -> match.offered().pickupAt())
		.thenComparing(match -> match.offered().dropoffAt())
		.thenComparing(match -> match.offered().section().pickup().seq())
		.thenComparing(match -> match.offered().section().dropoff().seq());

	/** One per ride, by ride id. @param offered sections between the two ends */
	static Map<UUID, Match> best(Collection<Offered> offered, Ends ends, Map<UUID, Confirmed> confirmed) {
		return offered.stream()
			.map(section -> new Match(section, ends.origins().get(section.section().pickup().placeId()),
					ends.destinations().get(section.section().dropoff().placeId()), confirmed.get(section.rideId())))
			.collect(Collectors.toMap(match -> match.offered().rideId(), Function.identity(),
					BinaryOperator.minBy(BEST_SECTION)));
	}

	private int walk() {
		return originWalk + destinationWalk;
	}

	Offer ride() {
		return offered.section().ride();
	}

	long fareMinor() {
		return offered.price().farePerSeat().amountMinor();
	}

	int passengers() {
		return confirmed == null ? 0 : confirmed.passengers();
	}

	private long revenueMinor() {
		return confirmed == null ? 0 : confirmed.revenueMinor();
	}

	private boolean stillConditional() {
		return !offered.onTheWay() && ride().departureCommitment() == DepartureCommitment.CONDITIONAL;
	}

	/** Conditional: how close to the minimum, the part furthest from it. Guaranteed or under way: how full. */
	double fill() {
		Offer ride = ride();
		if (!stillConditional()) {
			return (double) passengers() / ride.seatsTotal();
		}
		double byPassengers = ride.minimumPassengers() == null ? 1 : (double) passengers() / ride.minimumPassengers();
		double byRevenue = ride.minimumJourneyRevenue() == null ? 1
				: (double) revenueMinor() / ride.minimumJourneyRevenue().amountMinor();
		return Math.min(byPassengers, byRevenue);
	}

	/** This booking would make a conditional ride depart that is still short of its minimum. */
	boolean fillsMinimum(int seats) {
		Offer ride = ride();
		return stillConditional() && fill() < 1
				&& (ride.minimumPassengers() == null || passengers() + seats >= ride.minimumPassengers())
				&& (ride.minimumJourneyRevenue() == null || revenueMinor()
						+ offered.price().total().amountMinor() >= ride.minimumJourneyRevenue().amountMinor());
	}

	/** A conditional ride with fewer passengers than it needs. */
	boolean lacksPassengers() {
		return stillConditional() && ride().minimumPassengers() != null && passengers() < ride().minimumPassengers();
	}

}
