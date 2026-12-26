package com.condoride.api.ride.application;

import java.time.Clock;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;

import com.condoride.api.geo.application.PlaceService;
import com.condoride.api.geo.application.PlaceView;
import com.condoride.api.notification.application.Notice;
import com.condoride.api.notification.application.Notice.At;
import com.condoride.api.notification.application.Notice.Count;
import com.condoride.api.notification.application.Notice.Name;
import com.condoride.api.notification.application.Notice.Target;
import com.condoride.api.notification.application.Notice.TargetKind;
import com.condoride.api.notification.application.NoticeType;
import com.condoride.api.notification.application.Notifier;
import com.condoride.api.platform.time.Tomorrow;
import com.condoride.api.ride.infrastructure.RideStore;
import com.condoride.jooq.ride.tables.records.RideStopsRecord;
import com.condoride.jooq.ride.tables.records.RidesRecord;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import org.springframework.stereotype.Component;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * Reminds drivers in the evening of the rides they published for the next day (technical design §16): one message each,
 * however many rides, in the same way as the booking module reminds passengers.
 */
@Component
class TomorrowTrips {

	static final int PAGE = 500;

	private static final Logger log = LoggerFactory.getLogger(TomorrowTrips.class);

	private final RideStore rides;

	private final PlaceService places;

	private final Notifier notifier;

	private final TransactionTemplate tx;

	private final Clock clock;

	TomorrowTrips(RideStore rides, PlaceService places, Notifier notifier, TransactionTemplate tx, Clock clock) {
		this.rides = rides;
		this.places = places;
		this.notifier = notifier;
		this.tx = tx;
		this.clock = clock;
	}

	void run() {
		Optional<Tomorrow> tomorrow = Tomorrow.inTheEvening(clock.instant());
		if (tomorrow.isEmpty()) {
			log.warn("Too late to remind drivers of the next day");
			return;
		}
		Tomorrow day = tomorrow.get();
		List<UUID> page = List.of();
		do {
			page = rides.driversBetween(day.from(), day.to(), page.isEmpty() ? null : page.getLast(), PAGE);
			for (UUID driverId : page) {
				try {
					tx.executeWithoutResult(status -> remind(driverId, day));
				}
				catch (RuntimeException ex) {
					log.error("Could not remind driver {} of the next day", driverId, ex);
				}
			}
		}
		while (page.size() == PAGE);
	}

	private void remind(UUID driverId, Tomorrow day) {
		List<RidesRecord> trips = rides.notStartedBetween(driverId, day.from(), day.to());
		if (trips.isEmpty()) {
			return;
		}
		RidesRecord first = trips.getFirst();
		List<RideStopsRecord> stops = rides.stops(List.of(first.getId())).get(first.getId());
		UUID from = stops.getFirst().getPlaceId();
		UUID to = stops.getLast().getPlaceId();
		Map<UUID, PlaceView> byId = places.findAll(Set.of(from, to));
		notifier.send(new Notice(NoticeType.TRIPS_TOMORROW, driverId,
				Map.of("from", name(byId.get(from)), "to", name(byId.get(to)), "at", new At(first.getDepartureAt()),
						"count", new Count(trips.size())),
				// With several, the app opens the list.
				trips.size() == 1 ? new Target(TargetKind.DRIVER_RIDE, first.getId(), Map.of()) : null,
				"trips-tomorrow:" + driverId + ":" + day.date(), day.from(), first.getDepartureAt()));
	}

	private static Name name(PlaceView place) {
		return new Name(place.nameEn(), place.nameAm());
	}

}
