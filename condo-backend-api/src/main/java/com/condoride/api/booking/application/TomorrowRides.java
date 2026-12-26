package com.condoride.api.booking.application;

import java.time.Clock;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;

import com.condoride.api.booking.infrastructure.BookingStore;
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
import com.condoride.api.ride.application.RideStatus;
import com.condoride.api.ride.application.Rides;
import com.condoride.api.ride.application.Rides.Ride;
import com.condoride.jooq.booking.tables.records.BookingsRecord;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import org.springframework.stereotype.Component;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * Reminds passengers in the evening of what they booked for the next day (technical design §16): one message each,
 * however many bookings. The key of the message is the person and the day, so a second round tells only those the
 * first one has not reached.
 */
@Component
class TomorrowRides {

	static final int PAGE = 500;

	private static final Logger log = LoggerFactory.getLogger(TomorrowRides.class);

	private final BookingStore bookings;

	private final Rides rides;

	private final PlaceService places;

	private final Notifier notifier;

	private final TransactionTemplate tx;

	private final Clock clock;

	TomorrowRides(BookingStore bookings, Rides rides, PlaceService places, Notifier notifier, TransactionTemplate tx,
			Clock clock) {
		this.bookings = bookings;
		this.rides = rides;
		this.places = places;
		this.notifier = notifier;
		this.tx = tx;
		this.clock = clock;
	}

	void run() {
		Optional<Tomorrow> tomorrow = Tomorrow.inTheEvening(clock.instant());
		if (tomorrow.isEmpty()) {
			log.warn("Too late to remind passengers of the next day");
			return;
		}
		Tomorrow day = tomorrow.get();
		List<UUID> page = List.of();
		do {
			page = bookings.passengersBetween(day.from(), day.to(), page.isEmpty() ? null : page.getLast(), PAGE);
			for (UUID passengerId : page) {
				try {
					tx.executeWithoutResult(status -> remind(passengerId, day));
				}
				catch (RuntimeException ex) {
					log.error("Could not remind passenger {} of the next day", passengerId, ex);
				}
			}
		}
		while (page.size() == PAGE);
	}

	private void remind(UUID passengerId, Tomorrow day) {
		List<BookingsRecord> booked = bookings.confirmedBetween(passengerId, day.from(), day.to());
		Map<UUID, Ride> byId = rides
			.findAll(booked.stream().map(BookingsRecord::getRideId).collect(Collectors.toSet()));
		// The bookings of a ride that was just cancelled follow a moment later.
		List<BookingsRecord> running = booked.stream()
			.filter(booking -> RideStatus.ACTIVE.contains(byId.get(booking.getRideId()).status()))
			.toList();
		if (running.isEmpty()) {
			return;
		}
		BookingsRecord first = running.getFirst();
		Map<UUID, PlaceView> stops = places.findAll(Set.of(first.getPickupPlaceId(), first.getDropoffPlaceId()));
		notifier.send(new Notice(NoticeType.RIDES_TOMORROW, passengerId,
				Map.of("from", name(stops.get(first.getPickupPlaceId())), "to", name(stops.get(first.getDropoffPlaceId())),
						"at", new At(first.getPickupAt()), "count", new Count(running.size())),
				// With several, the app opens the list.
				running.size() == 1 ? new Target(TargetKind.BOOKING, first.getId(), Map.of()) : null,
				"rides-tomorrow:" + passengerId + ":" + day.date(), day.from(), first.getPickupAt()));
	}

	private static Name name(PlaceView place) {
		return new Name(place.nameEn(), place.nameAm());
	}

}
