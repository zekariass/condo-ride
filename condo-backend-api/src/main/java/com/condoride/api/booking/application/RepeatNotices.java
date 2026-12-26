package com.condoride.api.booking.application;

import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

import com.condoride.api.booking.application.RepeatTypes.PauseReason;
import com.condoride.api.geo.application.PlaceService;
import com.condoride.api.geo.application.PlaceView;
import com.condoride.api.notification.application.Notice;
import com.condoride.api.notification.application.Notice.At;
import com.condoride.api.notification.application.Notice.Count;
import com.condoride.api.notification.application.Notice.Name;
import com.condoride.api.notification.application.Notice.Param;
import com.condoride.api.notification.application.Notice.Target;
import com.condoride.api.notification.application.Notice.TargetKind;
import com.condoride.api.notification.application.Notice.Word;
import com.condoride.api.notification.application.NoticeType;
import com.condoride.api.notification.application.Notifier;
import com.condoride.api.platform.id.Ids;
import com.condoride.api.ride.application.Rides;
import com.condoride.api.ride.application.Rides.Ride;
import com.condoride.jooq.booking.tables.records.BookingsRecord;
import com.condoride.jooq.booking.tables.records.RecurringSeatBookingsRecord;

import org.springframework.stereotype.Component;

/**
 * Messages about repeating bookings: one about many days, never one for each (API specification §3.14). A single day is
 * told like any other booking. All of these need a transaction, and are written once per call.
 */
@Component
class RepeatNotices {

	private final Rides rides;

	private final PlaceService places;

	private final BookingNotices single;

	private final Notifier notifier;

	RepeatNotices(Rides rides, PlaceService places, BookingNotices single, Notifier notifier) {
		this.rides = rides;
		this.places = places;
		this.single = single;
		this.notifier = notifier;
	}

	/** @param booked soonest first; may be empty when {@code begins} */
	void booked(RecurringSeatBookingsRecord repeat, List<BookingsRecord> booked, boolean begins) {
		if (booked.size() == 1 && !begins) {
			single.confirmed(booked.getFirst(), booked.getFirst().getId());
			return;
		}
		Instant first = booked.isEmpty() ? null : booked.getFirst().getPickupAt();
		toPassenger(NoticeType.REPEAT_STARTED, repeat, params(repeat, booked.size(), first));
		if (!booked.isEmpty()) {
			toDriver(NoticeType.REPEAT_SEAT_BOOKED, repeat, booked);
		}
	}

	void released(RecurringSeatBookingsRecord repeat, List<BookingsRecord> released) {
		toDriver(NoticeType.REPEAT_SEAT_ENDED, repeat, released);
	}

	/** @param first the soonest ride of the missed days */
	void missed(RecurringSeatBookingsRecord repeat, int days, Ride first) {
		Instant at = first.stops()
			.stream()
			.filter(stop -> stop.placeId().equals(repeat.getPickupPlaceId()))
			.map(Rides.Stop::plannedDepartureAt)
			.findFirst()
			.orElse(first.departureAt());
		toPassenger(NoticeType.REPEAT_DAYS_MISSED, repeat, params(repeat, days, at));
	}

	void pausedChanged(RecurringSeatBookingsRecord repeat) {
		Map<String, Param> params = params(repeat, null, null);
		params.put("reason", new Word(PauseReason.valueOf(repeat.getPauseReason()).name()));
		toPassenger(NoticeType.REPEAT_PAUSED_CHANGED, repeat, params);
	}

	void pausedNoShows(RecurringSeatBookingsRecord repeat) {
		toPassenger(NoticeType.REPEAT_PAUSED_NO_SHOWS, repeat, params(repeat, null, null));
	}

	/** By the driver, or because the last day is over: a passenger who ends it knows. */
	void ended(RecurringSeatBookingsRecord repeat) {
		Map<String, Param> params = params(repeat, null, null);
		params.put("reason", new Word("REPEAT_" + repeat.getEndReason()));
		toPassenger(NoticeType.REPEAT_ENDED, repeat, params);
	}

	private void toPassenger(NoticeType type, RecurringSeatBookingsRecord repeat, Map<String, Param> params) {
		send(type, repeat.getPassengerUserId(), params,
				new Target(TargetKind.RECURRING_BOOKING, repeat.getId(), Map.of()));
	}

	/** Opens the first of the rides: drivers have no page about a passenger's repeating booking. */
	private void toDriver(NoticeType type, RecurringSeatBookingsRecord repeat, List<BookingsRecord> bookings) {
		BookingsRecord first = bookings.getFirst();
		send(type, rides.find(first.getRideId()).orElseThrow().driverId(),
				params(repeat, bookings.size(), first.getPickupAt()),
				new Target(TargetKind.DRIVER_RIDE, first.getRideId(), Map.of()));
	}

	private void send(NoticeType type, UUID userId, Map<String, Param> params, Target target) {
		notifier.send(new Notice(type, userId, params, target, "repeat:" + Ids.newId() + ":" + userId, null, null));
	}

	private Map<String, Param> params(RecurringSeatBookingsRecord repeat, Integer days, Instant first) {
		Map<UUID, PlaceView> byId = places.findAll(Set.of(repeat.getPickupPlaceId(), repeat.getDropoffPlaceId()));
		Map<String, Param> params = new LinkedHashMap<>();
		params.put("from", name(byId.get(repeat.getPickupPlaceId())));
		params.put("to", name(byId.get(repeat.getDropoffPlaceId())));
		if (days != null) {
			params.put("count", new Count(days));
		}
		if (first != null) {
			params.put("at", new At(first));
		}
		return params;
	}

	private static Name name(PlaceView place) {
		return new Name(place.nameEn(), place.nameAm());
	}

}
