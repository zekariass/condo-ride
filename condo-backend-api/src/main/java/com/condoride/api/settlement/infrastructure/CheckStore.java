package com.condoride.api.settlement.infrastructure;

import java.util.Optional;

import com.condoride.jooq.settlement.tables.records.CheckRunsRecord;
import org.jooq.DSLContext;

import org.springframework.stereotype.Repository;

import static com.condoride.jooq.settlement.Tables.CHECK_RUNS;

/** Results of the finance checks. */
@Repository
public class CheckStore {

	private final DSLContext db;

	CheckStore(DSLContext db) {
		this.db = db;
	}

	public void insert(CheckRunsRecord run) {
		db.insertInto(CHECK_RUNS).set(run).execute();
	}

	public Optional<CheckRunsRecord> latest() {
		return db.selectFrom(CHECK_RUNS).orderBy(CHECK_RUNS.FINISHED_AT.desc(), CHECK_RUNS.ID.desc()).limit(1).fetchOptional();
	}

}
