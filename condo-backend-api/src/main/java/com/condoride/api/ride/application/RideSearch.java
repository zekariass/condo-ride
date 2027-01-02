package com.condoride.api.ride.application;

import java.time.Clock;
import java.time.Instant;
import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import com.condoride.api.platform.money.Money;
import com.condoride.api.ride.application.RideTypes.DepartureCommitment;
import com.condoride.api.ride.infrastructure.RideSearchStore;

import org.springframework.stereotype.Service;

/**
 * Finds rides that are open for booking (technical design §9.4), going by what the ride module knows: status, cutoff,
 * the ride's own pickups and drop-offs, order of the stops and free seats. Whether the driver, the vehicle and the
 * route are still valid is for the caller to check.
 */
@Service
public class RideSearch {

	private final RideSearchStore store;

	private final Clock clock;

	RideSearch(RideSearchStore store, Clock clock) {
		this.store = store;
		this.clock = clock;
	}

	/**
	 * Every fitting pair of a pickup and a later drop-off, so one ride can appear several times. The nearest to
	 * {@link Query#target()} first.
	 */
	public List<Section> find(Query query) {
		if (nowhere(query.originPlaceIds()) || nowhere(query.destinationPlaceIds())) {
			return List.of();
		}
		return store.sections(query, clock.instant());
	}

	/**
	 * Like {@link #find}, among rides that are under way and take requests. Where the vehicle is and whether it can
	 * still be joined is for the booking module to say; the times are the planned ones.
	 */
	public List<Section> findOnTheWay(OnTheWayQuery query) {
		return nowhere(query.originPlaceIds()) || nowhere(query.destinationPlaceIds()) ? List.of()
				: store.sectionsOnTheWay(query);
	}

	private static boolean nowhere(Collection<UUID> placeIds) {
		return placeIds != null && placeIds.isEmpty();
	}

	/** Like {@link #departures}, among rides that are under way and take requests. */
	public List<Section> departuresOnTheWay(UUID passengerId, Collection<UUID> routeVersionIds, int limit) {
		return routeVersionIds.isEmpty() ? List.of() : store.departuresOnTheWay(passengerId, routeVersionIds, limit);
	}

	/**
	 * Rides of these route versions that depart from {@code from} until before {@code to} and still have a seat between
	 * some pickup and drop-off, soonest first. The section is from the first pickup to the last drop-off, which may have no
	 * seat left itself.
	 */
	public List<Section> departures(UUID passengerId, Collection<UUID> routeVersionIds, Instant from, Instant to,
			int limit) {
		return routeVersionIds.isEmpty() ? List.of()
				: store.departures(passengerId, routeVersionIds, from, to, clock.instant(), limit);
	}

	/** The recurring schedule of each of these rides that belongs to one, by ride id. */
	public Map<UUID, UUID> schedules(Collection<UUID> rideIds) {
		return rideIds.isEmpty() ? Map.of() : store.schedules(rideIds);
	}

	/**
	 * @param passengerId rides this user drives are left out; {@code null} for nobody in particular
	 * @param originPlaceIds {@code null} for any, like {@code destinationPlaceIds}: only together with {@code rideIds}
	 * @param from with {@code to}, both included: the time at the pickup, or at the drop-off when {@code byArrival}
	 * @param target the time results should be near
	 * @param vehicleCategoryCode {@code null} for any
	 * @param cashOnly only rides that accept cash
	 * @param publishedAfter {@code null} for any
	 * @param departingAfter excluded; {@code null} for any
	 * @param departingUntil included; {@code null} for any
	 * @param rideIds only these rides; {@code null} for any
	 * @param limit the most sections to return
	 */
	public record Query(UUID passengerId, Collection<UUID> originPlaceIds, Collection<UUID> destinationPlaceIds,
			Instant from, Instant to, boolean byArrival, Instant target, int seats, String vehicleCategoryCode,
			boolean cashOnly, Instant publishedAfter, Instant departingAfter, Instant departingUntil,
			Collection<UUID> rideIds, int limit) {
	}

	/** The members mean the same as in {@link Query}. */
	public record OnTheWayQuery(UUID passengerId, Collection<UUID> originPlaceIds,
			Collection<UUID> destinationPlaceIds, int seats, String vehicleCategoryCode, boolean cashOnly,
			Instant publishedAfter, Collection<UUID> rideIds, int limit) {
	}

	/** @param seatsFree on every segment between the two stops */
	public record Section(Offer ride, Point pickup, Point dropoff, int seatsFree) {
	}

	/** @param at planned departure from a pickup, planned arrival at a drop-off */
	public record Point(int seq, UUID placeId, int offsetM, Instant at) {
	}

	/**
	 * The ride itself. {@code minimumPassengers}, {@code minimumJourneyRevenue}, {@code decisionDeadlineAt}: CONDITIONAL
	 * only.
	 *
	 * @param cashAllowed in results of a search: whether the driver agreed to cash. Whether the platform has it on is for
	 * the caller to ask, once for all results.
	 */
	public record Offer(UUID id, UUID driverId, UUID vehicleId, String vehicleCategoryCode, UUID routeVersionId,
			Instant departureAt, Instant publishedAt, int seatsTotal, boolean cashAllowed, boolean digitalAllowed,
			DepartureCommitment departureCommitment, Integer minimumPassengers, Money minimumJourneyRevenue,
			Instant decisionDeadlineAt) {

		public static Offer of(Rides.Ride ride) {
			return new Offer(ride.id(), ride.driverId(), ride.vehicleId(), ride.vehicleCategoryCode(),
					ride.routeVersionId(), ride.departureAt(), ride.publishedAt(), ride.seatsTotal(), ride.cashAllowed(),
					ride.digitalAllowed(), ride.departureCommitment(), ride.minimumPassengers(),
					ride.minimumJourneyRevenue(), ride.conditionalDeadlineAt());
		}

	}

}
