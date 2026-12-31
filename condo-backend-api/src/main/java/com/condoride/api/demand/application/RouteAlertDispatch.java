package com.condoride.api.demand.application;

import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;

import com.condoride.api.booking.application.RideBookings;
import com.condoride.api.demand.application.OfferedSections.Offered;
import com.condoride.api.demand.infrastructure.RouteAlertMatchStore;
import com.condoride.api.geo.application.PlaceCatalog;
import com.condoride.api.geo.application.PlaceCatalog.StopPlace;
import com.condoride.api.notification.application.Notice;
import com.condoride.api.notification.application.Notice.At;
import com.condoride.api.notification.application.Notice.Count;
import com.condoride.api.notification.application.Notice.Name;
import com.condoride.api.notification.application.Notice.Target;
import com.condoride.api.notification.application.Notice.TargetKind;
import com.condoride.api.notification.application.NoticeType;
import com.condoride.api.notification.application.Notifier;
import com.condoride.api.passenger.application.SavedRoute;
import com.condoride.api.passenger.application.SavedRoutes;
import com.condoride.api.platform.metrics.Tally;
import com.condoride.api.platform.time.TimeConfig;
import com.condoride.jooq.demand.tables.records.RouteAlertMatchesRecord;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import org.springframework.stereotype.Component;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * Tells passengers about the rides found for their alerts (technical design §9.6): one message per alert, however many
 * rides were found together. A match waits a little first, because the rides of a new schedule arrive one by one.
 *
 * <p>Minutes can pass between a match and its message, so everything is asked again: the alert as it is now, and
 * whether the ride can still be booked. Each alert has its own transaction with its matches locked, so two instances
 * never send the same message, and an alert that fails does not hold up the others.
 */
@Component
class RouteAlertDispatch {

	static final int PAGE = 500;

	private static final Logger log = LoggerFactory.getLogger(RouteAlertDispatch.class);

	private final RouteAlertMatchStore matches;

	private final RouteAlertMatching matching;

	private final SavedRoutes savedRoutes;

	private final RideBookings bookings;

	private final PlaceCatalog places;

	private final Notifier notifier;

	private final DemandProperties properties;

	private final TransactionTemplate tx;

	private final Clock clock;

	private final Tally tally;

	RouteAlertDispatch(RouteAlertMatchStore matches, RouteAlertMatching matching, SavedRoutes savedRoutes,
			RideBookings bookings, PlaceCatalog places, Notifier notifier, DemandProperties properties,
			TransactionTemplate tx, Clock clock, Tally tally) {
		this.matches = matches;
		this.matching = matching;
		this.savedRoutes = savedRoutes;
		this.bookings = bookings;
		this.places = places;
		this.notifier = notifier;
		this.properties = properties;
		this.tx = tx;
		this.clock = clock;
		this.tally = tally;
	}

	void run() {
		Instant before = clock.instant().minus(properties.alertSettle());
		int sent = 0;
		List<UUID> page = List.of();
		do {
			page = matches.alertsDue(before, page.isEmpty() ? null : page.getLast(), PAGE);
			sent += dispatch(page, before);
		}
		while (page.size() == PAGE);
		if (sent > 0) {
			log.info("{} route alert messages", sent);
		}
	}

	private int dispatch(List<UUID> alertIds, Instant before) {
		if (alertIds.isEmpty()) {
			return 0;
		}
		// Many alerts wait for the same few rides, so these are read once.
		Set<UUID> rideIds = matches.pendingRides(alertIds);
		OfferedRides offered = matching.offeredBy(rideIds);
		int sent = 0;
		for (UUID alertId : alertIds) {
			try {
				sent += Boolean.TRUE.equals(tx.execute(status -> dispatch(alertId, before, rideIds, offered))) ? 1 : 0;
			}
			catch (RuntimeException ex) {
				log.error("Could not send the message of route alert {}", alertId, ex);
			}
		}
		return sent;
	}

	private boolean dispatch(UUID alertId, Instant before, Set<UUID> known, OfferedRides offered) {
		List<RouteAlertMatchesRecord> pending = matches.lockPending(alertId);
		if (pending.stream().noneMatch(match -> !match.getMatchedAt().isAfter(before))) {
			// Another instance was faster.
			return false;
		}
		// A ride that was found since the others were read waits for the next round.
		List<RouteAlertMatchesRecord> rows = pending.stream().filter(match -> known.contains(match.getRideId())).toList();
		Optional<SavedRoute> alert = savedRoutes.find(alertId).filter(SavedRoute::alertsEnabled);
		List<Found> found = alert.map(enabled -> found(enabled, rows, offered)).orElse(List.of());
		List<UUID> announced = found.stream().map(Found::matchId).toList();
		List<UUID> others = rows.stream()
			.map(RouteAlertMatchesRecord::getId)
			.filter(id -> !announced.contains(id))
			.toList();
		if (!others.isEmpty()) {
			matches.skipped(others);
		}
		if (found.isEmpty()) {
			return false;
		}
		matches.notified(announced, clock.instant());
		notifier.send(notice(alert.orElseThrow(), found));
		tally.count("condoride.route.alerts.sent");
		return true;
	}

	/** The rides to tell about, soonest first. */
	private List<Found> found(SavedRoute alert, List<RouteAlertMatchesRecord> rows, OfferedRides offered) {
		Set<UUID> announced = rows.stream().anyMatch(row -> row.getScheduleId() != null)
				? matches.announcedSchedules(alert.id()) : Set.of();
		List<Found> fitting = new ArrayList<>();
		for (RouteAlertMatchesRecord row : rows) {
			if (row.getScheduleId() == null || !announced.contains(row.getScheduleId())) {
				offered.fit(alert, row.getRideId())
					.ifPresent(match -> fitting.add(new Found(row.getId(), match.offered())));
			}
		}
		PassengerPlans plans = PassengerPlans.of(bookings, Set.of(alert.userId()),
				fitting.stream().map(Found::offered).toList());
		return fitting.stream()
			.filter(ride -> plans.allow(alert.userId(), ride.offered()))
			.sorted(Comparator.comparing((Found ride) -> ride.offered().pickupAt()).thenComparing(Found::matchId))
			.toList();
	}

	private Notice notice(SavedRoute alert, List<Found> found) {
		Offered first = found.getFirst().offered();
		Map<UUID, StopPlace> ends = places.findAll(Set.of(alert.originPlaceId(), alert.destinationPlaceId()));
		Target target = found.size() == 1
				? new Target(TargetKind.RIDE, first.rideId(),
						Map.of("pickup", first.section().pickup().placeId().toString(), "dropoff",
								first.section().dropoff().placeId().toString(), "seats", Integer.toString(alert.seats())))
				: new Target(TargetKind.SAVED_ROUTE, alert.id(),
						Map.of("day", LocalDate.ofInstant(first.pickupAt(), TimeConfig.ADDIS_ABABA).toString()));
		return new Notice(NoticeType.ROUTE_ALERT_MATCHED, alert.userId(),
				Map.of("from", name(ends.get(alert.originPlaceId())), "to", name(ends.get(alert.destinationPlaceId())),
						"at", new At(first.pickupAt()), "count", new Count(found.size())),
				target, "route-alert:" + found.getFirst().matchId(), found.getLast().offered().pickupAt(),
				first.pickupAt());
	}

	private static Name name(StopPlace place) {
		return new Name(place.nameEn(), place.nameAm());
	}

	private record Found(UUID matchId, Offered offered) {
	}

}
