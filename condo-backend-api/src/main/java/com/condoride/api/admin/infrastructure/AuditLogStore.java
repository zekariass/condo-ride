package com.condoride.api.admin.infrastructure;

import java.time.Instant;
import java.util.List;

import com.condoride.api.admin.application.AuditLog.Filter;
import com.condoride.jooq.admin.tables.records.AuditLogsRecord;
import org.jooq.Condition;
import org.jooq.DSLContext;
import org.jooq.impl.DSL;

import org.springframework.stereotype.Repository;

import static com.condoride.jooq.admin.Tables.AUDIT_LOGS;

@Repository
public class AuditLogStore {

	private final DSLContext db;

	AuditLogStore(DSLContext db) {
		this.db = db;
	}

	/**
	 * Newest first.
	 *
	 * @param before exclusive
	 * @param after the last one of the previous page, or {@code null}
	 */
	public List<AuditLogsRecord> list(Filter filter, Instant from, Instant before, Position after, int limit) {
		Condition condition = DSL.noCondition();
		if (filter.action() != null) {
			condition = condition.and(AUDIT_LOGS.ACTION.eq(filter.action())
				.or(AUDIT_LOGS.ACTION.startsWith(filter.action() + "_")));
		}
		if (filter.actorId() != null) {
			condition = condition.and(AUDIT_LOGS.ACTOR_ID.eq(filter.actorId()));
		}
		if (filter.targetType() != null) {
			condition = condition.and(AUDIT_LOGS.TARGET_TYPE.eq(filter.targetType()));
		}
		if (filter.targetId() != null) {
			condition = condition.and(AUDIT_LOGS.TARGET_ID.eq(filter.targetId()));
		}
		if (from != null) {
			condition = condition.and(AUDIT_LOGS.AT.ge(from));
		}
		if (before != null) {
			condition = condition.and(AUDIT_LOGS.AT.lt(before));
		}
		if (after != null) {
			condition = condition.and(DSL.row(AUDIT_LOGS.AT, AUDIT_LOGS.ID).lt(after.at(), after.id()));
		}
		return db.selectFrom(AUDIT_LOGS)
			.where(condition)
			.orderBy(AUDIT_LOGS.AT.desc(), AUDIT_LOGS.ID.desc())
			.limit(limit)
			.fetch();
	}

	public record Position(Instant at, long id) {
	}

}
