package com.condoride.api.safety.infrastructure;

import java.time.Instant;
import java.util.Collection;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import com.condoride.api.platform.id.Ids;
import com.condoride.api.safety.application.SupportTypes.Status;
import com.condoride.api.safety.application.SupportTypes.Topic;
import com.condoride.jooq.safety.tables.records.SupportCasesRecord;
import com.condoride.jooq.safety.tables.records.SupportEntriesRecord;
import org.jooq.Condition;
import org.jooq.DSLContext;
import org.jooq.TableField;
import org.jooq.impl.DSL;

import org.springframework.stereotype.Repository;

import static com.condoride.jooq.safety.Tables.SUPPORT_CASES;
import static com.condoride.jooq.safety.Tables.SUPPORT_ENTRIES;

@Repository
public class SupportStore {

	private static final int MINE = 50;

	private static final Condition OPEN = SUPPORT_CASES.STATUS.eq(DSL.inline(Status.OPEN.name()));

	private final DSLContext db;

	SupportStore(DSLContext db) {
		this.db = db;
	}

	/** Until the transaction ends, no other transaction can hold this user's lock. */
	public void lockUser(UUID userId) {
		db.execute("SELECT pg_advisory_xact_lock(hashtextextended(?, 0))", "safety.support_cases:" + userId);
	}

	/** @return whether the code was still free */
	public boolean insert(SupportCasesRecord supportCase) {
		return db.insertInto(SUPPORT_CASES)
			.set(supportCase)
			.onConflict(SUPPORT_CASES.CODE)
			.doNothing()
			.execute() == 1;
	}

	public Optional<SupportCasesRecord> find(UUID id) {
		return db.selectFrom(SUPPORT_CASES).where(SUPPORT_CASES.ID.eq(id)).fetchOptional();
	}

	public Optional<SupportCasesRecord> lock(UUID id) {
		return db.selectFrom(SUPPORT_CASES).where(SUPPORT_CASES.ID.eq(id)).forUpdate().fetchOptional();
	}

	/** The latest first. */
	public List<SupportCasesRecord> ofUser(UUID userId) {
		return db.selectFrom(SUPPORT_CASES)
			.where(SUPPORT_CASES.USER_ID.eq(userId))
			.orderBy(SUPPORT_CASES.LAST_MESSAGE_AT.desc(), SUPPORT_CASES.ID.desc())
			.limit(MINE)
			.fetch();
	}

	public int countNotClosed(UUID userId) {
		return db.fetchCount(SUPPORT_CASES,
				SUPPORT_CASES.USER_ID.eq(userId).and(SUPPORT_CASES.STATUS.ne(Status.CLOSED.name())));
	}

	/** Those who wait: longest first. The others: the latest first. {@code after} is the last row of the page before. */
	public List<SupportCasesRecord> page(Status status, Collection<Topic> topics, UUID assignedTo, Position after,
			int limit) {
		boolean waiting = status == Status.OPEN;
		TableField<SupportCasesRecord, Instant> time = waiting ? SUPPORT_CASES.WAITING_SINCE
				: SUPPORT_CASES.LAST_MESSAGE_AT;
		var row = DSL.row(time, SUPPORT_CASES.ID);
		Condition further = after == null ? DSL.noCondition()
				: waiting ? row.gt(after.at(), after.id()) : row.lt(after.at(), after.id());
		return db.selectFrom(SUPPORT_CASES)
			.where(SUPPORT_CASES.STATUS.eq(DSL.inline(status.name())))
			.and(SUPPORT_CASES.TOPIC.in(names(topics)))
			.and(assignedTo == null ? DSL.noCondition() : SUPPORT_CASES.ASSIGNED_TO.eq(assignedTo))
			.and(further)
			.orderBy(waiting ? time.asc() : time.desc(), waiting ? SUPPORT_CASES.ID.asc() : SUPPORT_CASES.ID.desc())
			.limit(limit)
			.fetch();
	}

	/** By code, or everything of these users; the latest first. */
	public List<SupportCasesRecord> search(String code, Collection<UUID> userIds, Collection<Topic> topics) {
		return db.selectFrom(SUPPORT_CASES)
			.where(SUPPORT_CASES.CODE.eq(code).or(SUPPORT_CASES.USER_ID.in(userIds)))
			.and(SUPPORT_CASES.TOPIC.in(names(topics)))
			.orderBy(SUPPORT_CASES.LAST_MESSAGE_AT.desc(), SUPPORT_CASES.ID.desc())
			.limit(MINE)
			.fetch();
	}

	public Counts counts(Collection<Topic> topics, Collection<Topic> safetyTopics) {
		return db
			.select(DSL.count(), DSL.count().filterWhere(SUPPORT_CASES.TOPIC.in(names(safetyTopics))),
					DSL.min(SUPPORT_CASES.WAITING_SINCE))
			.from(SUPPORT_CASES)
			.where(OPEN)
			.and(SUPPORT_CASES.TOPIC.in(names(topics)))
			.fetchSingle(row -> new Counts(row.value1(), row.value2(), row.value3()));
	}

	/** Writes what was changed in the record. */
	public void update(SupportCasesRecord supportCase) {
		db.executeUpdate(supportCase);
	}

	public UUID insertEntry(UUID caseId, String type, String actorType, UUID actorId, String text, Instant at) {
		UUID id = Ids.newId();
		db.insertInto(SUPPORT_ENTRIES)
			.set(new SupportEntriesRecord().setId(id)
				.setCaseId(caseId)
				.setType(type)
				.setActorType(actorType)
				.setActorId(actorId)
				.setText(text)
				.setAt(at))
			.execute();
		return id;
	}

	/** Oldest first. */
	public List<SupportEntriesRecord> entries(UUID caseId) {
		return db.selectFrom(SUPPORT_ENTRIES)
			.where(SUPPORT_ENTRIES.CASE_ID.eq(caseId))
			.orderBy(SUPPORT_ENTRIES.AT, SUPPORT_ENTRIES.ID)
			.fetch();
	}

	private static List<String> names(Collection<Topic> topics) {
		return topics.stream().map(Enum::name).sorted().toList();
	}

	public record Position(Instant at, UUID id) {
	}

	/** @param oldestWaitingSince {@code null} when nobody waits */
	public record Counts(int waiting, int waitingForSafety, Instant oldestWaitingSince) {
	}

}
