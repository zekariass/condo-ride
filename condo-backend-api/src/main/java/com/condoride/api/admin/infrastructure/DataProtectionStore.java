package com.condoride.api.admin.infrastructure;

import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import com.condoride.jooq.admin.tables.records.DataBreachesRecord;
import com.condoride.jooq.admin.tables.records.DataRequestsRecord;
import org.jooq.Condition;
import org.jooq.DSLContext;
import org.jooq.Row2;
import org.jooq.impl.DSL;

import org.springframework.stereotype.Repository;

import static com.condoride.jooq.admin.Tables.DATA_BREACHES;
import static com.condoride.jooq.admin.Tables.DATA_REQUESTS;

/** Requests about personal data, and breaches. Nothing is deleted. */
@Repository
public class DataProtectionStore {

	private final DSLContext db;

	DataProtectionStore(DSLContext db) {
		this.db = db;
	}

	/** Open ones: received first; closed ones: received last. All have the same time to be answered. */
	public List<DataRequestsRecord> requests(boolean open, Position<LocalDate> after, int limit) {
		Row2<LocalDate, UUID> place = DSL.row(DATA_REQUESTS.RECEIVED_ON, DATA_REQUESTS.ID);
		Condition condition = open ? DATA_REQUESTS.STATUS.eq(DSL.inline("OPEN"))
				: DATA_REQUESTS.STATUS.ne(DSL.inline("OPEN"));
		if (after != null) {
			condition = condition.and(open ? place.gt(after.at(), after.id()) : place.lt(after.at(), after.id()));
		}
		return db.selectFrom(DATA_REQUESTS)
			.where(condition)
			.orderBy(open ? DATA_REQUESTS.RECEIVED_ON.asc() : DATA_REQUESTS.RECEIVED_ON.desc(),
					open ? DATA_REQUESTS.ID.asc() : DATA_REQUESTS.ID.desc())
			.limit(limit)
			.fetch();
	}

	public Optional<DataRequestsRecord> lockRequest(UUID id) {
		return db.selectFrom(DATA_REQUESTS).where(DATA_REQUESTS.ID.eq(id)).forUpdate().fetchOptional();
	}

	public void insert(DataRequestsRecord row) {
		db.insertInto(DATA_REQUESTS).set(row).execute();
	}

	public void update(DataRequestsRecord row) {
		db.update(DATA_REQUESTS).set(row).where(DATA_REQUESTS.ID.eq(row.getId())).execute();
	}

	public List<DataBreachesRecord> breaches(Position<Instant> after, int limit) {
		return db.selectFrom(DATA_BREACHES)
			.where(after == null ? DSL.noCondition()
					: DSL.row(DATA_BREACHES.KNOWN_SINCE, DATA_BREACHES.ID).lt(after.at(), after.id()))
			.orderBy(DATA_BREACHES.KNOWN_SINCE.desc(), DATA_BREACHES.ID.desc())
			.limit(limit)
			.fetch();
	}

	public Optional<DataBreachesRecord> lockBreach(UUID id) {
		return db.selectFrom(DATA_BREACHES).where(DATA_BREACHES.ID.eq(id)).forUpdate().fetchOptional();
	}

	public void insert(DataBreachesRecord row) {
		db.insertInto(DATA_BREACHES).set(row).execute();
	}

	public void update(DataBreachesRecord row) {
		db.update(DATA_BREACHES).set(row).where(DATA_BREACHES.ID.eq(row.getId())).execute();
	}

	/** A place in a list. */
	public record Position<T>(T at, UUID id) {
	}

}
