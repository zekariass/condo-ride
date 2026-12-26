package com.condoride.api.safety.application;

import java.util.Map;
import java.util.Set;
import java.util.UUID;

import com.condoride.api.booking.application.FollowedTrips;
import com.condoride.api.booking.application.FollowedTrips.Trip;
import com.condoride.api.geo.application.PlaceService;
import com.condoride.api.safety.application.DeskViews.IncidentTrip;

import org.springframework.stereotype.Component;

/** A passenger's trip, the way staff sees it. */
@Component
class DeskTrips {

	private final FollowedTrips trips;

	private final PlaceService places;

	DeskTrips(FollowedTrips trips, PlaceService places) {
		this.trips = trips;
		this.places = places;
	}

	/** @param bookingId may be {@code null}: a driver has none */
	IncidentTrip of(UUID bookingId) {
		if (bookingId == null) {
			return null;
		}
		Trip trip = trips.find(bookingId).orElseThrow();
		Map<UUID, String> names = places.namesEn(Set.of(trip.pickupPlaceId(), trip.dropoffPlaceId()));
		return new IncidentTrip(trip.bookingId(), trip.code(), trip.status(), trip.seats(),
				names.get(trip.pickupPlaceId()), names.get(trip.dropoffPlaceId()), trip.pickupAt(), trip.dropoffAt());
	}

}
