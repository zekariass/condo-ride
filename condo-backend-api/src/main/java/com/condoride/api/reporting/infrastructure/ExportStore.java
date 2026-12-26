package com.condoride.api.reporting.infrastructure;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

import com.condoride.api.reporting.application.ExportKind;
import com.condoride.jooq.reporting.tables.records.ExportsRecord;
import org.jooq.DSLContext;
import org.jooq.impl.DSL;

import org.springframework.stereotype.Repository;

import static com.condoride.jooq.reporting.Tables.EXPORTS;

/** Which files were made. Rows are only added. */
@Repository
public class ExportStore {

	private final DSLContext db;

	ExportStore(DSLContext db) {
		this.db = db;
	}

	public void insert(ExportsRecord export) {
		db.insertInto(EXPORTS).set(export).execute();
	}

	/** @param after the last one of the previous page, or {@code null} */
	public List<ExportsRecord> list(List<ExportKind> kinds, Position after, int limit) {
		return db.selectFrom(EXPORTS)
			.where(EXPORTS.KIND.in(kinds.stream().map(Enum::name).toList()))
			.and(after == null ? DSL.noCondition()
					: DSL.row(EXPORTS.MADE_AT, EXPORTS.ID).lessThan(after.madeAt(), after.id()))
			.orderBy(EXPORTS.MADE_AT.desc(), EXPORTS.ID.desc())
			.limit(limit)
			.fetch();
	}

	public record Position(Instant madeAt, UUID id) {
	}

}
