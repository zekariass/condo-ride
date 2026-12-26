package com.condoride.api.demand.application;

import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;

import com.condoride.api.booking.application.RideBookings;
import com.condoride.api.demand.application.OfferedSections.Offered;
import com.condoride.api.demand.infrastructure.RouteAlertMatchStore;
import com.condoride.api.passenger.application.SavedRoute;
import com.condoride.api.passenger.application.SavedRoutes;
import com.condoride.api.platform.id.Ids;
import com.condoride.api.platform.time.TimeConfig;
import com.condoride.api.ride.application.RideSearch;
import com.condoride.jooq.demand.tables.records.RouteAlertMatchesRecord;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

/**
 * Finds the route alerts that a ride suits (technical design §9.6) and writes them down; {@link RouteAlertDispatch}
 * tells the passengers a little later. The ride is read once, however many alerts there are.
 */
@Component
class RouteAlertMatching {

	static final int PAGE = 1000;

	private static final Logger log = LoggerFactory.getLogger(RouteAlertMatching.class);

	private final RideMatcher matcher;

	private final WalkableStops walkable;

	private final RideSearch rides;

	private final RideBookings bookings;

	private final SavedRoutes savedRoutes;

	private final RouteAlertMatchStore matches;

	private final DemandProperties properties;

	private final Clock clock;

	RouteAlertMatching(RideMatcher matcher, WalkableStops walkable, RideSearch rides, RideBookings bookings,
			SavedRoutes savedRoutes, RouteAlertMatchStore matches, DemandProperties properties, Clock clock) {
		this.matcher = matcher;
		this.walkable = walkable;
		this.rides = rides;
		this.bookings = bookings;
		this.savedRoutes = savedRoutes;
		this.matches = matches;
		this.properties = properties;
		this.clock = clock;
	}

	/** What these rides offer now, within the days that alerts look ahead. */
	OfferedRides offeredBy(Collection<UUID> rideIds) {
		// Whole days, as recurring schedules are generated: the last of them counts to its end.
		Instant until = LocalDate.ofInstant(clock.instant(), TimeConfig.ADDIS_ABABA)
			.plusDays(properties.alertDaysAhead() + 1)
			.atStartOfDay(TimeConfig.ADDIS_ABABA)
			.toInstant()
			.minusMillis(1);
		return new OfferedRides(matcher.offeredBy(rideIds, until), walkable);
	}

	/** Can be repeated: an alert keeps one match per ride, and one that led to a message is never opened again. */
	@Transactional(propagation = Propagation.MANDATORY)
	void match(UUID rideId) {
		OfferedRides offered = offeredBy(List.of(rideId));
		Collection<Offered> sections = offered.all();
		if (sections.isEmpty()) {
			return;
		}
		Instant first = sections.stream().map(Offered::pickupAt).min(Instant::compareTo).orElseThrow();
		Instant last = sections.stream().map(Offered::pickupAt).max(Instant::compareTo).orElseThrow();
		Set<UUID> origins = offered.placesNearPickups();
		Set<UUID> destinations = offered.placesNearDropoffs();
		int found = 0;
		List<SavedRoute> page = List.of();
		do {
			page = savedRoutes.alerts(origins, destinations, first, last, page.isEmpty() ? null : page.getLast().id(),
					PAGE);
			found += store(rideId, page, offered, sections);
		}
		while (page.size() == PAGE);
		if (found > 0) {
			log.info("Ride {} suits {} route alerts", rideId, found);
		}
	}

	private int store(UUID rideId, List<SavedRoute> alerts, OfferedRides offered, Collection<Offered> sections) {
		Map<UUID, Match> fits = alerts.stream()
			.flatMap(alert -> offered.fit(alert, rideId).stream().map(match -> Map.entry(alert.id(), match)))
			.collect(Collectors.toMap(Map.Entry::getKey, Map.Entry::getValue));
		if (fits.isEmpty()) {
			return 0;
		}
		List<SavedRoute> fitting = alerts.stream().filter(alert -> fits.containsKey(alert.id())).toList();
		PassengerPlans plans = PassengerPlans.of(bookings,
				fitting.stream().map(SavedRoute::userId).collect(Collectors.toSet()), sections);
		List<SavedRoute> wanted = fitting.stream()
			.filter(alert -> plans.allow(alert.userId(), fits.get(alert.id()).offered()))
			.toList();
		// An alert deleted since it was read would fail the whole page.
		Set<UUID> kept = savedRoutes.keepEnabled(wanted.stream().map(SavedRoute::id).toList());
		if (kept.isEmpty()) {
			return 0;
		}
		UUID scheduleId = rides.schedules(List.of(rideId)).get(rideId);
		Instant now = clock.instant();
		return matches.add(wanted.stream()
			.filter(alert -> kept.contains(alert.id()))
			.map(alert -> row(alert, fits.get(alert.id()).offered(), scheduleId, now))
			.toList());
	}

	private static RouteAlertMatchesRecord row(SavedRoute alert, Offered offered, UUID scheduleId, Instant now) {
		return new RouteAlertMatchesRecord().setId(Ids.newId())
			.setSavedRouteId(alert.id())
			.setRideId(offered.rideId())
			.setScheduleId(scheduleId)
			.setPassengerUserId(alert.userId())
			.setDepartureAt(offered.pickupAt())
			.setPickupPlaceId(offered.section().pickup().placeId())
			.setDropoffPlaceId(offered.section().dropoff().placeId())
			.setMatchedAt(now)
			.setStatus("PENDING");
	}

}
