package com.condoride.api.pricing.infrastructure;

import java.util.Optional;
import java.util.UUID;

import com.condoride.jooq.pricing.tables.records.FareQuotesRecord;
import org.jooq.DSLContext;

import org.springframework.stereotype.Repository;

import static com.condoride.jooq.pricing.Tables.FARE_QUOTES;

/** Stored quotes: written once, never changed. */
@Repository
public class QuoteStore {

	private final DSLContext db;

	QuoteStore(DSLContext db) {
		this.db = db;
	}

	public void insert(FareQuotesRecord quote) {
		db.insertInto(FARE_QUOTES).set(quote).execute();
	}

	public Optional<FareQuotesRecord> find(UUID id) {
		return db.selectFrom(FARE_QUOTES).where(FARE_QUOTES.ID.eq(id)).fetchOptional();
	}

}
