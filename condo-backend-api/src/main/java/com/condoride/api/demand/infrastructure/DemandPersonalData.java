package com.condoride.api.demand.infrastructure;

import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.stream.Collectors;
import java.util.stream.Stream;

import com.condoride.api.geo.application.PlaceCatalog;
import com.condoride.api.geo.application.PlaceCatalog.StopPlace;
import com.condoride.api.platform.privacy.DataCopy;
import com.condoride.api.platform.privacy.DataCopy.Chapter;
import com.condoride.api.platform.privacy.DataCopy.Name;
import com.condoride.api.platform.privacy.PersonalData;
import com.condoride.jooq.demand.tables.records.MatchSearchesRecord;
import org.jooq.DSLContext;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

import org.springframework.stereotype.Repository;

import static com.condoride.jooq.demand.Tables.MATCH_SEARCHES;
import static com.condoride.jooq.demand.Tables.ROUTE_ALERT_MATCHES;

/** Searches say where somebody wanted to go and when. */
@Repository
class DemandPersonalData implements PersonalData {

	private final DSLContext db;

	private final PlaceCatalog places;

	private final JsonMapper json;

	DemandPersonalData(DSLContext db, PlaceCatalog places, JsonMapper json) {
		this.db = db;
		this.places = places;
		this.json = json;
	}

	@Override
	public void erase(UUID userId, Instant now) {
		db.deleteFrom(MATCH_SEARCHES).where(MATCH_SEARCHES.PASSENGER_USER_ID.eq(userId)).execute();
		db.deleteFrom(ROUTE_ALERT_MATCHES).where(ROUTE_ALERT_MATCHES.PASSENGER_USER_ID.eq(userId)).execute();
	}

	@Override
	public void copyTo(UUID userId, DataCopy copy) {
		List<Search> searches = db.selectFrom(MATCH_SEARCHES)
			.where(MATCH_SEARCHES.PASSENGER_USER_ID.eq(userId))
			.orderBy(MATCH_SEARCHES.CREATED_AT.desc())
			.fetch(this::read);
		Map<UUID, StopPlace> ends = places.findAll(searches.stream()
			.flatMap(search -> Stream.of(search.from(), search.to()))
			.map(Spot::placeId)
			.filter(id -> id != null)
			.collect(Collectors.toSet()));
		var rows = copy.table(Chapter.SEARCHES, "searchedAt", "from", "to", "seats", "found");
		searches.forEach(search -> rows.row(search.at(), write(ends, search.from()), write(ends, search.to()),
				search.seats(), search.found()));
	}

	private Search read(MatchSearchesRecord row) {
		JsonNode criteria = json.readTree(row.getCriteria().data()).path("criteria");
		return new Search(row.getCreatedAt(), Spot.of(criteria.path("origin")), Spot.of(criteria.path("destination")),
				criteria.path("seats").asInt(), row.getResultCount());
	}

	private static Object write(Map<UUID, StopPlace> places, Spot spot) {
		StopPlace place = spot.placeId() == null ? null : places.get(spot.placeId());
		return place != null ? new Name(place.nameEn(), place.nameAm()) : spot.point();
	}

	private record Search(Instant at, Spot from, Spot to, int seats, int found) {
	}

	/** A place, or a point as {@code 9.031, 38.756}. */
	private record Spot(UUID placeId, String point) {

		static Spot of(JsonNode node) {
			JsonNode place = node.path("placeId");
			JsonNode point = node.path("point");
			return new Spot(place.isString() ? UUID.fromString(place.asString()) : null,
					point.isObject() ? point.path("lat").asString() + ", " + point.path("lng").asString() : null);
		}

	}

}
