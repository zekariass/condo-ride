package com.condoride.api.demand.infrastructure;

import java.time.Instant;
import java.util.Collection;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import com.condoride.api.demand.application.RoutesWanted;
import com.condoride.jooq.demand.tables.records.SearchRoutesRecord;
import org.jooq.DSLContext;
import org.jooq.Field;
import org.jooq.JSONB;
import org.jooq.impl.DSL;

import org.springframework.stereotype.Repository;

import static com.condoride.jooq.demand.Tables.MATCH_SEARCHES;
import static com.condoride.jooq.demand.Tables.SEARCH_ROUTES;

@Repository
public class SearchStore {

	private final DSLContext db;

	SearchStore(DSLContext db) {
		this.db = db;
	}

	/** @param criteria JSON; {@code results}: JSON array of rides with their scores, best first */
	public void insert(UUID id, UUID passengerId, SearchPath path, String criteria, int weightsVersion, int resultCount,
			String results, int routeCount, Instant now) {
		db.insertInto(MATCH_SEARCHES)
			.set(MATCH_SEARCHES.ID, id)
			.set(MATCH_SEARCHES.PASSENGER_USER_ID, passengerId)
			.set(MATCH_SEARCHES.PATH, path.name())
			.set(MATCH_SEARCHES.CRITERIA, JSONB.valueOf(criteria))
			.set(MATCH_SEARCHES.WEIGHTS_VERSION, weightsVersion)
			.set(MATCH_SEARCHES.RESULT_COUNT, resultCount)
			.set(MATCH_SEARCHES.TOP_RESULTS, JSONB.valueOf(results))
			.set(MATCH_SEARCHES.ROUTE_COUNT, (short) routeCount)
			.set(MATCH_SEARCHES.CREATED_AT, now)
			.execute();
	}

	/** @param to of the search's window, after {@code from} */
	public void insertRoutes(UUID searchId, UUID passengerId, Collection<UUID> routeIds, int seats, Instant from,
			Instant to) {
		db.batchInsert(routeIds.stream()
			.map(routeId -> new SearchRoutesRecord(searchId, routeId, passengerId, (short) seats, from, to))
			.toList()).execute();
	}

	/** Searches on some route whose window touches the time between the two. */
	public List<Wanted> wantedBetween(Instant from, Instant to) {
		return db.selectFrom(SEARCH_ROUTES)
			.where(SEARCH_ROUTES.WANTED_TO.gt(from))
			.and(SEARCH_ROUTES.WANTED_FROM.lt(to))
			.fetch(row -> new Wanted(row.getRouteId(), row.getPassengerUserId(), row.getSeats(), row.getWantedFrom(),
					row.getWantedTo()));
	}

	/** Searches on some route for a ride that leaves in the time, at the earliest. */
	public List<RoutesWanted.Search> wantedFrom(Instant from, Instant until) {
		return db
			.select(SEARCH_ROUTES.ROUTE_ID, SEARCH_ROUTES.PASSENGER_USER_ID, SEARCH_ROUTES.WANTED_FROM,
					SEARCH_ROUTES.WANTED_TO, MATCH_SEARCHES.RESULT_COUNT)
			.from(SEARCH_ROUTES)
			.join(MATCH_SEARCHES)
			.on(MATCH_SEARCHES.ID.eq(SEARCH_ROUTES.SEARCH_ID))
			// The end of a search is after its start, and is what the index knows.
			.where(SEARCH_ROUTES.WANTED_TO.gt(from))
			.and(SEARCH_ROUTES.WANTED_FROM.ge(from))
			.and(SEARCH_ROUTES.WANTED_FROM.lt(until))
			.fetch(row -> new RoutesWanted.Search(row.value1(), row.value2(), row.value3(), row.value4(),
					row.value5() > 0));
	}

	/** Searches since then between two places that no route joined, the ways that most people wanted first. */
	public List<Unserved> withoutRoute(Instant since, int limit) {
		Field<UUID> origin = place("origin");
		Field<UUID> destination = place("destination");
		Field<Integer> people = DSL.countDistinct(MATCH_SEARCHES.PASSENGER_USER_ID);
		Field<Instant> last = DSL.max(MATCH_SEARCHES.CREATED_AT);
		return db.select(origin, destination, people, last)
			.from(MATCH_SEARCHES)
			.where(MATCH_SEARCHES.ROUTE_COUNT.eq(DSL.inline((short) 0)))
			.and(MATCH_SEARCHES.CREATED_AT.ge(since))
			.and(origin.isNotNull())
			.and(destination.isNotNull())
			.groupBy(origin, destination)
			.orderBy(people.desc(), last.desc())
			.limit(limit)
			.fetch(row -> new Unserved(row.value1(), row.value2(), row.value3(), row.value4()));
	}

	/** Of the stored criteria; NULL for a point. */
	private static Field<UUID> place(String end) {
		return DSL.field("({0} #>> {1})::uuid", UUID.class, MATCH_SEARCHES.CRITERIA,
				DSL.inline(new String[] { "criteria", end, "placeId" }));
	}

	/** Only the passenger's own, and only one of this path. */
	public Optional<Search> find(UUID id, UUID passengerId, SearchPath path) {
		return db.select(MATCH_SEARCHES.CRITERIA, MATCH_SEARCHES.TOP_RESULTS)
			.from(MATCH_SEARCHES)
			.where(MATCH_SEARCHES.ID.eq(id))
			.and(MATCH_SEARCHES.PASSENGER_USER_ID.eq(passengerId))
			.and(MATCH_SEARCHES.PATH.eq(path.name()))
			.fetchOptional(row -> new Search(row.value1().data(), row.value2().data()));
	}

	public int purgeCreatedBefore(Instant cutoff) {
		return db.deleteFrom(MATCH_SEARCHES).where(MATCH_SEARCHES.CREATED_AT.lt(cutoff)).execute();
	}

	/** Somebody looked for a ride that this route could offer. */
	public record Wanted(UUID routeId, UUID passengerId, int seats, Instant from, Instant to) {
	}

	public record Unserved(UUID originPlaceId, UUID destinationPlaceId, int people, Instant lastSearchedAt) {
	}

	/** Both are JSON, as in {@link #insert}. */
	public record Search(String criteria, String results) {
	}

	public enum SearchPath {

		BROWSE, SMART_SEARCH

	}

}
