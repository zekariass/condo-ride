package com.condoride.api.booking.application;

import java.time.Clock;
import java.time.Instant;
import java.util.Collection;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;

import com.condoride.api.booking.application.BookingViews.EnRoute;
import com.condoride.api.booking.infrastructure.BookingStore;
import com.condoride.api.driver.application.PublishEligibility;
import com.condoride.api.driver.application.PublishEligibility.Standing;
import com.condoride.api.geo.application.LatLng;
import com.condoride.api.geo.application.RouteCatalog;
import com.condoride.api.geo.application.RouteCatalog.RouteVersion;
import com.condoride.api.ride.application.RideRuns;
import com.condoride.api.ride.application.RideRuns.Position;
import com.condoride.api.ride.application.RideRuns.Progress;
import com.condoride.api.ride.application.Rides;
import com.condoride.api.ride.application.Rides.Ride;
import com.condoride.api.ride.application.Rides.Stop;

import org.springframework.stereotype.Service;

/**
 * Whether a passenger could ask to join rides on their way now (technical design §8.3), for whoever shows them. It asks
 * the rules of {@link Bookability}, so what search offers can be quoted at once. That the passenger travels elsewhere at
 * that time only the quote says, as it does for rides that have not started. Whether the driver may take cash is the same
 * question for every kind of ride: whoever shows them asks {@link CashEligibility#restricted}.
 *
 * <p>Reads only, and with the same few queries however many sections are asked about.
 */
@Service
public class JoinableRides {

	private final Rides rides;

	private final RideRuns runs;

	private final PublishEligibility eligibility;

	private final RouteCatalog routes;

	private final BookingStore bookings;

	private final JoiningRules joining;

	private final Clock clock;

	JoinableRides(Rides rides, RideRuns runs, PublishEligibility eligibility, RouteCatalog routes,
			BookingStore bookings, JoiningRules joining, Clock clock) {
		this.rides = rides;
		this.runs = runs;
		this.eligibility = eligibility;
		this.routes = routes;
		this.bookings = bookings;
		this.joining = joining;
		this.clock = clock;
	}

	/**
	 * Every section gets an answer. A ride that is not on its way is {@link Refusal#NOT_AVAILABLE}.
	 *
	 * @param passengerId {@code null} for nobody in particular: whether it is their own ride, or one they asked to join,
	 * is then for the caller to check
	 */
	public Map<Section, Answer> ask(UUID passengerId, Collection<Section> sections, int seats) {
		if (sections.isEmpty()) {
			return Map.of();
		}
		Map<UUID, Ride> byId = rides.findAll(sections.stream().map(Section::rideId).collect(Collectors.toSet()));
		JoiningRules.Joining rule = joining.current();
		List<Ride> joinable = byId.values().stream().filter(ride -> Bookability.joinable(ride, rule)).toList();
		Set<UUID> joinableIds = joinable.stream().map(Ride::id).collect(Collectors.toSet());
		Known known = joinable.isEmpty() ? new Known(Set.of(), Map.of(), Map.of(), Map.of())
				: new Known(bookings.ridesTaken(joinableIds, passengerId),
						eligibility.checkAll(joinable.stream().map(JoinableRides::trip).collect(Collectors.toSet())),
						routes.findAll(joinable.stream().map(Ride::routeVersionId).collect(Collectors.toSet())),
						runs.progress(joinableIds));
		// After reading: an answer must not count on time that has already gone by.
		Instant now = clock.instant();
		Map<Section, Answer> answers = new HashMap<>();
		sections.forEach(section -> answers.computeIfAbsent(section,
				asked -> answer(byId.get(asked.rideId()), asked, passengerId, seats, known, rule, now)));
		return answers;
	}

	private Answer answer(Ride ride, Section section, UUID passengerId, int seats, Known known,
			JoiningRules.Joining rule, Instant now) {
		if (ride == null) {
			return Answer.no(Refusal.NOT_AVAILABLE);
		}
		if (Bookability.ownRide(ride, passengerId)) {
			return Answer.no(Refusal.OWN_RIDE);
		}
		if (known.taken().contains(ride.id())) {
			return Answer.no(Refusal.ALREADY_ASKED);
		}
		if (!Bookability.joinable(ride, rule)
				|| !Bookability.serves(stop(ride, section.pickupSeq()), stop(ride, section.dropoffSeq()))
				|| !Bookability.valid(known.versions().get(ride.routeVersionId()).route(),
						known.standings().get(trip(ride)).eligibility())) {
			return Answer.no(Refusal.NOT_AVAILABLE);
		}
		Progress progress = known.progress().get(ride.id());
		Approach approach = Bookability
			.approach(ride, progress, section.pickupSeq(), section.dropoffSeq(), rule.minPickupLead(), now)
			.orElse(null);
		if (approach == null) {
			return Answer.no(Refusal.NOT_REACHABLE);
		}
		if (!Bookability.seatsFree(ride, section.pickupSeq(), section.dropoffSeq(), seats)) {
			return Answer.no(Refusal.FULL);
		}
		return new Answer(null, new Joining(EnRoute.of(progress, section.pickupSeq(), approach.pickupAt(), now),
				approach.dropoffAt(), near(progress.position())));
	}

	private static PublishEligibility.Trip trip(Ride ride) {
		return new PublishEligibility.Trip(ride.driverId(), ride.vehicleId(), Bookability.departureDay(ride));
	}

	private static Stop stop(Ride ride, int seq) {
		return ride.stops().stream().filter(stop -> stop.seq() == seq).findFirst().orElseThrow();
	}

	/** Three decimals are about 100 m: the exact position is for the people on the ride. */
	private static LatLng near(Position position) {
		return new LatLng(Math.round(position.lat() * 1000) / 1000.0, Math.round(position.lng() * 1000) / 1000.0);
	}

	/** From one stop of a ride to a later one. */
	public record Section(UUID rideId, int pickupSeq, int dropoffSeq) {
	}

	/** Exactly one of the two is {@code null}. */
	public record Answer(Refusal refusal, Joining joining) {

		static Answer no(Refusal refusal) {
			return new Answer(refusal, null);
		}

		public boolean yes() {
			return joining != null;
		}

	}

	/**
	 * @param enRoute the vehicle on its way to the pickup
	 * @param dropoffAt estimated arrival
	 * @param near where the vehicle is, to about 100 m
	 */
	public record Joining(EnRoute enRoute, Instant dropoffAt, LatLng near) {

		public Instant pickupAt() {
			return enRoute.estimatedPickupAt();
		}

	}

	/** The first that applies. */
	public enum Refusal {

		OWN_RIDE,
		/** Asked to join it before, whatever became of that, or has a booking on it. */
		ALREADY_ASKED,
		/** Not on its way or not taking requests; or driver, vehicle, documents or route are no longer valid. */
		NOT_AVAILABLE,
		/** The pickup is passed or too close, or nobody knows where the vehicle is. */
		NOT_REACHABLE,
		FULL

	}

	/** @param taken rides the passenger has a booking on or asked to join */
	private record Known(Set<UUID> taken, Map<PublishEligibility.Trip, Standing> standings,
			Map<UUID, RouteVersion> versions, Map<UUID, Progress> progress) {
	}

}
