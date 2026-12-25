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

	/** @param criteria JSON; {@code rideIds}: JSON array, best first */
	public void insert(UUID id, UUID passengerId, String criteria, int weightsVersion, int resultCount, String rideIds,
			Instant now) {
		db.insertInto(MATCH_SEARCHES)
			.set(MATCH_SEARCHES.ID, id)
			.set(MATCH_SEARCHES.PASSENGER_USER_ID, passengerId)
			.set(MATCH_SEARCHES.PATH, "BROWSE")
			.set(MATCH_SEARCHES.CRITERIA, JSONB.valueOf(criteria))
			.set(MATCH_SEARCHES.WEIGHTS_VERSION, weightsVersion)
			.set(MATCH_SEARCHES.RESULT_COUNT, resultCount)
			.set(MATCH_SEARCHES.TOP_RESULTS, JSONB.valueOf(rideIds))
			.set(MATCH_SEARCHES.CREATED_AT, now)
			.execute();
	}

	/** Only the passenger's own. */
	public Optional<Search> find(UUID id, UUID passengerId) {
		return db.select(MATCH_SEARCHES.CRITERIA, MATCH_SEARCHES.TOP_RESULTS)
			.from(MATCH_SEARCHES)
			.where(MATCH_SEARCHES.ID.eq(id))
			.and(MATCH_SEARCHES.PASSENGER_USER_ID.eq(passengerId))
			.and(MATCH_SEARCHES.PATH.eq("BROWSE"))
			.fetchOptional(row -> new Search(row.value1().data(), row.value2().data()));
	}

	public int purgeCreatedBefore(Instant cutoff) {
		return db.deleteFrom(MATCH_SEARCHES).where(MATCH_SEARCHES.CREATED_AT.lt(cutoff)).execute();
	}

	/** Both are JSON. */
	public record Search(String criteria, String rideIds) {
	}

}
