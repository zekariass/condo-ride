package com.condoride.api.ride.application;

import java.util.Map;
import java.util.Set;
import java.util.UUID;

import com.condoride.api.geo.application.PlaceService;
import com.condoride.api.geo.application.PlaceView;
import com.condoride.api.notification.application.Notice;
import com.condoride.api.notification.application.Notice.At;
import com.condoride.api.notification.application.Notice.Name;
import com.condoride.api.notification.application.Notice.Target;
import com.condoride.api.notification.application.Notice.TargetKind;
import com.condoride.api.notification.application.Notice.Word;
import com.condoride.api.notification.application.NoticeType;
import com.condoride.api.notification.application.Notifier;
import com.condoride.api.ride.application.RideEvents.RideNotOperated;
import com.condoride.api.ride.application.Rides.Ride;

import org.springframework.modulith.events.ApplicationModuleListener;
import org.springframework.stereotype.Component;

/**
 * Tells a driver that the system ended their ride. Passengers hear of it from the booking module, and a driver whose
 * rides end with a suspension hears of that.
 */
@Component
class RideNotices {

	private final Rides rides;

	private final PlaceService places;

	private final Notifier notifier;

	RideNotices(Rides rides, PlaceService places, Notifier notifier) {
		this.rides = rides;
		this.places = places;
		this.notifier = notifier;
	}

	@ApplicationModuleListener
	void on(RideNotOperated event) {
		Ride ride = rides.find(event.rideId()).orElseThrow();
		UUID first = ride.stops().getFirst().placeId();
		UUID last = ride.stops().getLast().placeId();
		Map<UUID, PlaceView> byId = places.findAll(Set.of(first, last));
		notifier.send(new Notice(NoticeType.RIDE_NOT_OPERATED_DRIVER, event.driverId(),
				Map.of("from", name(byId.get(first)), "to", name(byId.get(last)), "at", new At(ride.departureAt()),
						"reason", new Word(event.reasonCode())),
				new Target(TargetKind.DRIVER_RIDE, ride.id(), Map.of()), event.eventId() + ":" + event.driverId(), null,
				ride.departureAt()));
	}

	private static Name name(PlaceView place) {
		return new Name(place.nameEn(), place.nameAm());
	}

}
