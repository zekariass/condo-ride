package com.condoride.api.admin.infrastructure;

import java.time.Instant;
import java.util.Collection;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

import com.condoride.api.admin.application.ApprovalFilter;
import com.condoride.api.admin.application.ApprovalStatus;
import com.condoride.jooq.admin.tables.records.ApprovalRequestsRecord;
import org.jooq.Condition;
import org.jooq.DSLContext;
import org.jooq.JSONB;
import org.jooq.TableField;
import org.jooq.impl.DSL;
import tools.jackson.databind.json.JsonMapper;

import org.springframework.stereotype.Repository;

import static com.condoride.jooq.admin.Tables.APPROVAL_REQUESTS;

@Repository
public class ApprovalStore {

	private final DSLContext db;

	private final JsonMapper json;

	ApprovalStore(DSLContext db, JsonMapper json) {
		this.db = db;
		this.json = json;
	}

	/** @return {@code false} when a request of this type is already open for the target */
	public boolean insert(ApprovalRequestsRecord request) {
		return db.insertInto(APPROVAL_REQUESTS)
			.set(request)
			.onConflict(APPROVAL_REQUESTS.ACTION_TYPE, APPROVAL_REQUESTS.TARGET_TYPE, APPROVAL_REQUESTS.TARGET_ID)
			.where(APPROVAL_REQUESTS.STATUS.eq(DSL.inline(ApprovalStatus.PENDING.name())))
			.doNothing()
			.execute() == 1;
	}

	public Optional<ApprovalRequestsRecord> find(UUID id) {
		return db.selectFrom(APPROVAL_REQUESTS).where(APPROVAL_REQUESTS.ID.eq(id)).fetchOptional();
	}

	public List<ApprovalRequestsRecord> findAll(Collection<UUID> ids) {
		return ids.isEmpty() ? List.of() : db.selectFrom(APPROVAL_REQUESTS).where(APPROVAL_REQUESTS.ID.in(ids)).fetch();
	}

	public Optional<ApprovalRequestsRecord> lock(UUID id) {
		return db.selectFrom(APPROVAL_REQUESTS).where(APPROVAL_REQUESTS.ID.eq(id)).forUpdate().fetchOptional();
	}

	public void close(UUID id, ApprovalStatus status, UUID decidedBy, String reason, Instant now) {
		db.update(APPROVAL_REQUESTS)
			.set(APPROVAL_REQUESTS.STATUS, status.name())
			.set(APPROVAL_REQUESTS.DECIDED_BY, decidedBy)
			.set(APPROVAL_REQUESTS.DECIDED_AT, now)
			.set(APPROVAL_REQUESTS.DECISION_REASON, reason)
			.set(APPROVAL_REQUESTS.VERSION, APPROVAL_REQUESTS.VERSION.plus(1))
			.where(APPROVAL_REQUESTS.ID.eq(id))
			.execute();
	}

	/** Leaves out requests that somebody is deciding on at this moment. */
	public List<ApprovalRequestsRecord> lockOverdue(Instant now, int limit) {
		return db.selectFrom(APPROVAL_REQUESTS)
			.where(APPROVAL_REQUESTS.STATUS.eq(ApprovalStatus.PENDING.name()))
			.and(APPROVAL_REQUESTS.EXPIRES_AT.le(now))
			.orderBy(APPROVAL_REQUESTS.EXPIRES_AT)
			.limit(limit)
			.forUpdate()
			.skipLocked()
			.fetch();
	}

	/**
	 * Newest first: by the request, or by the decision for {@code DECIDED}.
	 *
	 * @param after the last request of the previous page, or {@code null}
	 */
	public List<ApprovalRequestsRecord> list(ApprovalFilter filter, String type, String targetId, Position after,
			int limit) {
		boolean decided = filter == ApprovalFilter.DECIDED;
		TableField<ApprovalRequestsRecord, Instant> at = decided ? APPROVAL_REQUESTS.DECIDED_AT
				: APPROVAL_REQUESTS.REQUESTED_AT;
		Condition condition = DSL.noCondition();
		if (decided) {
			condition = condition.and(APPROVAL_REQUESTS.STATUS.ne(DSL.inline(ApprovalStatus.PENDING.name())));
		}
		else if (filter != null) {
			condition = condition.and(APPROVAL_REQUESTS.STATUS.eq(filter.name()));
		}
		if (type != null) {
			condition = condition.and(APPROVAL_REQUESTS.ACTION_TYPE.eq(type));
		}
		if (targetId != null) {
			condition = condition.and(APPROVAL_REQUESTS.TARGET_ID.eq(targetId));
		}
		if (after != null) {
			condition = condition.and(DSL.row(at, APPROVAL_REQUESTS.ID)
				.lt(DSL.val(after.at()), DSL.val(after.id())));
		}
		return db.selectFrom(APPROVAL_REQUESTS)
			.where(condition)
			.orderBy(at.desc(), APPROVAL_REQUESTS.ID.desc())
			.limit(limit)
			.fetch();
	}

	/** Open requests whose payload has this member, oldest first. */
	public List<ApprovalRequestsRecord> open(String payloadMember, String value) {
		return db.selectFrom(APPROVAL_REQUESTS)
			.where(APPROVAL_REQUESTS.STATUS.eq(ApprovalStatus.PENDING.name()))
			.and(member(payloadMember, value))
			.orderBy(APPROVAL_REQUESTS.REQUESTED_AT, APPROVAL_REQUESTS.ID)
			.fetch();
	}

	/** The oldest one where a target has several, of different types. */
	public Map<String, UUID> openAbout(String targetType, Collection<String> targetIds) {
		Map<String, UUID> found = new HashMap<>();
		db.select(APPROVAL_REQUESTS.TARGET_ID, APPROVAL_REQUESTS.ID)
			.from(APPROVAL_REQUESTS)
			.where(APPROVAL_REQUESTS.STATUS.eq(ApprovalStatus.PENDING.name()))
			.and(APPROVAL_REQUESTS.TARGET_TYPE.eq(targetType))
			.and(APPROVAL_REQUESTS.TARGET_ID.eq(DSL.any(targetIds.toArray(String[]::new))))
			.orderBy(APPROVAL_REQUESTS.REQUESTED_AT, APPROVAL_REQUESTS.ID)
			.forEach(row -> found.putIfAbsent(row.value1(), row.value2()));
		return found;
	}

	public boolean openOrExecuted(String type, Map<String, String> payloadMembers) {
		Condition condition = APPROVAL_REQUESTS.ACTION_TYPE.eq(DSL.inline(type))
			.and(APPROVAL_REQUESTS.STATUS.in(DSL.inline(ApprovalStatus.PENDING.name()),
					DSL.inline(ApprovalStatus.EXECUTED.name())));
		for (Map.Entry<String, String> entry : payloadMembers.entrySet()) {
			condition = condition.and(member(entry.getKey(), entry.getValue()));
		}
		return db.fetchExists(APPROVAL_REQUESTS, condition);
	}

	public int countPending() {
		return db.fetchCount(APPROVAL_REQUESTS, APPROVAL_REQUESTS.STATUS.eq(ApprovalStatus.PENDING.name()));
	}

	public JSONB toJson(Object value) {
		return JSONB.valueOf(json.writeValueAsString(value));
	}

	public <T> T fromJson(JSONB value, Class<T> type) {
		return json.readValue(value.data(), type);
	}

	private static Condition member(String name, String value) {
		return DSL.condition("{0} ->> {1} = {2}", APPROVAL_REQUESTS.PAYLOAD, DSL.inline(name), DSL.val(value));
	}

	/** A place in the list. */
	public record Position(Instant at, UUID id) {
	}

}
