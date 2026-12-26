package com.condoride.api.demand.infrastructure;

import java.time.Instant;
import java.util.Optional;
import java.util.UUID;

import org.jooq.DSLContext;
import org.jooq.JSONB;

import org.springframework.stereotype.Repository;

import static com.condoride.jooq.demand.Tables.MATCH_SEARCHES;

@Repository
public class SearchStore {

	private final DSLContext db;

	SearchStore(DSLContext db) {
		this.db = db;
	}

	/** @param criteria JSON; {@code results}: JSON array of rides with their scores, best first */
	public void insert(UUID id, UUID passengerId, SearchPath path, String criteria, int weightsVersion, int resultCount,
			String results, Instant now) {
		db.insertInto(MATCH_SEARCHES)
			.set(MATCH_SEARCHES.ID, id)
			.set(MATCH_SEARCHES.PASSENGER_USER_ID, passengerId)
			.set(MATCH_SEARCHES.PATH, path.name())
			.set(MATCH_SEARCHES.CRITERIA, JSONB.valueOf(criteria))
			.set(MATCH_SEARCHES.WEIGHTS_VERSION, weightsVersion)
			.set(MATCH_SEARCHES.RESULT_COUNT, resultCount)
			.set(MATCH_SEARCHES.TOP_RESULTS, JSONB.valueOf(results))
			.set(MATCH_SEARCHES.CREATED_AT, now)
			.execute();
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

	/** Both are JSON, as in {@link #insert}. */
	public record Search(String criteria, String results) {
	}

	public enum SearchPath {

		BROWSE, SMART_SEARCH

	}

}
