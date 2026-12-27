package com.condoride.api.passenger.infrastructure;

import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.stream.Collectors;
import java.util.stream.Stream;

import com.condoride.api.geo.application.PlaceCatalog;
import com.condoride.api.geo.application.PlaceCatalog.StopPlace;
import com.condoride.api.passenger.application.SavedRoute;
import com.condoride.api.platform.privacy.DataCopy;
import com.condoride.api.platform.privacy.DataCopy.Chapter;
import com.condoride.api.platform.privacy.DataCopy.Name;
import com.condoride.api.platform.privacy.DataCopy.Weekdays;
import com.condoride.api.platform.privacy.PersonalData;
import org.jooq.DSLContext;

import org.springframework.stereotype.Repository;

import static com.condoride.jooq.passenger.Tables.SAVED_ROUTES;
import static com.condoride.jooq.passenger.Tables.TRUSTED_CONTACTS;

/** Nothing here is needed by anybody else: all of it goes, and what route alerts found goes with them. */
@Repository
class PassengerPersonalData implements PersonalData {

	private final DSLContext db;

	private final TrustedContactStore contacts;

	private final SavedRouteStore routes;

	private final PlaceCatalog places;

	PassengerPersonalData(DSLContext db, TrustedContactStore contacts, SavedRouteStore routes, PlaceCatalog places) {
		this.db = db;
		this.contacts = contacts;
		this.routes = routes;
		this.places = places;
	}

	@Override
	public void erase(UUID userId, Instant now) {
		db.deleteFrom(TRUSTED_CONTACTS).where(TRUSTED_CONTACTS.USER_ID.eq(userId)).execute();
		db.deleteFrom(SAVED_ROUTES).where(SAVED_ROUTES.USER_ID.eq(userId)).execute();
	}

	@Override
	public void copyTo(UUID userId, DataCopy copy) {
		var contactRows = copy.table(Chapter.TRUSTED_CONTACTS, "name", "phone");
		contacts.list(userId).forEach(contact -> contactRows.row(contact.name(), contact.phone()));

		List<SavedRoute> saved = routes.list(userId);
		Map<UUID, StopPlace> ends = places.findAll(saved.stream()
			.flatMap(route -> Stream.of(route.originPlaceId(), route.destinationPlaceId()))
			.collect(Collectors.toSet()));
		var routeRows = copy.table(Chapter.SAVED_ROUTES, "from", "to", "days", "earliest", "latest", "seats", "alert", "since");
		saved.forEach(route -> routeRows.row(name(ends, route.originPlaceId()), name(ends, route.destinationPlaceId()),
				new Weekdays(route.daysOfWeek()), route.windowStart(), route.windowEnd(), route.seats(),
				route.alertsEnabled(), route.createdAt()));
	}

	private static Name name(Map<UUID, StopPlace> places, UUID id) {
		StopPlace place = places.get(id);
		return place == null ? null : new Name(place.nameEn(), place.nameAm());
	}

}
