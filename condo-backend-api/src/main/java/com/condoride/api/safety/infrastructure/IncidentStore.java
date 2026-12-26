package com.condoride.api.safety.infrastructure;

import java.time.Instant;
import java.util.Collection;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import com.condoride.api.platform.id.Ids;
import com.condoride.api.safety.application.SosTypes.Status;
import com.condoride.jooq.safety.tables.records.IncidentEntriesRecord;
import com.condoride.jooq.safety.tables.records.IncidentTextsRecord;
import com.condoride.jooq.safety.tables.records.IncidentsRecord;
import org.jooq.Condition;
import org.jooq.DSLContext;
import org.jooq.impl.DSL;
import org.locationtech.jts.geom.Geometry;

import org.springframework.stereotype.Repository;

import static com.condoride.jooq.safety.Tables.INCIDENTS;
import static com.condoride.jooq.safety.Tables.INCIDENT_ENTRIES;
import static com.condoride.jooq.safety.Tables.INCIDENT_TEXTS;

@Repository
public class IncidentStore {

	private static final String SOS = "SOS";

	private static final Condition NOT_CLOSED = INCIDENTS.STATUS.ne(DSL.inline(Status.CLOSED.name()));

	private final DSLContext db;

	IncidentStore(DSLContext db) {
		this.db = db;
	}

	/** Until the transaction ends, no other transaction can hold this user's lock. */
	public void lockReporter(UUID userId) {
		db.execute("SELECT pg_advisory_xact_lock(hashtextextended(?, 0))", "safety.incidents:" + userId);
	}

	public void insert(IncidentsRecord incident) {
		db.insertInto(INCIDENTS).set(incident).execute();
	}

	public Optional<IncidentsRecord> find(UUID id) {
		return db.selectFrom(INCIDENTS).where(INCIDENTS.ID.eq(id)).fetchOptional();
	}

	public Optional<IncidentsRecord> lock(UUID id) {
		return db.selectFrom(INCIDENTS).where(INCIDENTS.ID.eq(id)).forUpdate().fetchOptional();
	}

	public Optional<IncidentsRecord> openSos(UUID userId, UUID rideId) {
		return db.selectFrom(INCIDENTS)
			.where(INCIDENTS.REPORTER_USER_ID.eq(userId))
			.and(INCIDENTS.RIDE_ID.eq(rideId))
			.and(INCIDENTS.KIND.eq(DSL.inline(SOS)))
			.and(NOT_CLOSED)
			.fetchOptional();
	}

	/** Not older than what is known. */
	public void locate(UUID id, Geometry location, Double accuracyM, Instant at) {
		db.update(INCIDENTS)
			.set(INCIDENTS.LOCATION, location)
			.set(INCIDENTS.LOCATION_ACCURACY_M, accuracyM == null ? null : accuracyM.floatValue())
			.set(INCIDENTS.LOCATION_AT, at)
			.where(INCIDENTS.ID.eq(id))
			.and(NOT_CLOSED)
			.and(INCIDENTS.LOCATION_AT.isNull().or(INCIDENTS.LOCATION_AT.le(at)))
			.execute();
	}

	public void safe(UUID id, Instant at) {
		db.update(INCIDENTS).set(INCIDENTS.SAFE_AT, at).where(INCIDENTS.ID.eq(id)).execute();
	}

	/** Back to the beginning: somebody has to look at it again. */
	public void reopen(UUID id) {
		db.update(INCIDENTS)
			.set(INCIDENTS.STATUS, Status.OPEN.name())
			.setNull(INCIDENTS.SAFE_AT)
			.setNull(INCIDENTS.HANDLED_BY)
			.setNull(INCIDENTS.TAKEN_AT)
			.where(INCIDENTS.ID.eq(id))
			.execute();
	}

	public void take(UUID id, UUID staffId, Instant at) {
		db.update(INCIDENTS)
			.set(INCIDENTS.STATUS, Status.IN_PROGRESS.name())
			.set(INCIDENTS.HANDLED_BY, staffId)
			.set(INCIDENTS.TAKEN_AT, at)
			.where(INCIDENTS.ID.eq(id))
			.execute();
	}

	public void close(UUID id, UUID staffId, String outcome, Instant at) {
		db.update(INCIDENTS)
			.set(INCIDENTS.STATUS, Status.CLOSED.name())
			.set(INCIDENTS.OUTCOME, outcome)
			.set(INCIDENTS.CLOSED_BY, staffId)
			.set(INCIDENTS.CLOSED_AT, at)
			.where(INCIDENTS.ID.eq(id))
			.execute();
	}

	/** Newest first. {@code after} is the last row of the page before. */
	public List<IncidentsRecord> page(Collection<Status> statuses, Position after, int limit) {
		return db.selectFrom(INCIDENTS)
			.where(INCIDENTS.STATUS.in(statuses.stream().map(Enum::name).toList()))
			.and(after == null ? DSL.noCondition()
					: DSL.row(INCIDENTS.CREATED_AT, INCIDENTS.ID).lt(after.createdAt(), after.id()))
			.orderBy(INCIDENTS.CREATED_AT.desc(), INCIDENTS.ID.desc())
			.limit(limit)
			.fetch();
	}

	/** Open calls and those somebody takes care of, in this order. */
	public Counts counts() {
		return db.select(DSL.count().filterWhere(INCIDENTS.STATUS.eq(Status.OPEN.name())),
				DSL.count().filterWhere(INCIDENTS.STATUS.eq(Status.IN_PROGRESS.name())),
				DSL.min(INCIDENTS.CREATED_AT).filterWhere(INCIDENTS.STATUS.eq(Status.OPEN.name())))
			.from(INCIDENTS)
			.where(NOT_CLOSED)
			.fetchSingle(row -> new Counts(row.value1(), row.value2(), row.value3()));
	}

	// ------------------------------------------------------------------------------------------------ entries

	public void insertEntry(UUID incidentId, String type, String actorType, UUID actorId, String note, Instant at) {
		db.insertInto(INCIDENT_ENTRIES)
			.set(new IncidentEntriesRecord().setId(Ids.newId())
				.setIncidentId(incidentId)
				.setType(type)
				.setActorType(actorType)
				.setActorId(actorId)
				.setNote(note)
				.setAt(at))
			.execute();
	}

	/** Oldest first. */
	public List<IncidentEntriesRecord> entries(UUID incidentId) {
		return db.selectFrom(INCIDENT_ENTRIES)
			.where(INCIDENT_ENTRIES.INCIDENT_ID.eq(incidentId))
			.orderBy(INCIDENT_ENTRIES.AT, INCIDENT_ENTRIES.ID)
			.fetch();
	}

	// ------------------------------------------------------------------------------------------------ texts

	/** Sends the same again when it was sent before: the caller makes sure that this is meant. */
	public void queueText(IncidentTextsRecord text) {
		db.insertInto(INCIDENT_TEXTS)
			.set(text)
			.onConflict(INCIDENT_TEXTS.INCIDENT_ID, INCIDENT_TEXTS.TYPE, INCIDENT_TEXTS.PHONE_E164)
			.doUpdate()
			.set(INCIDENT_TEXTS.STATUS, "PENDING")
			.set(INCIDENT_TEXTS.ATTEMPTS, (short) 0)
			.set(INCIDENT_TEXTS.NEXT_ATTEMPT_AT, text.getNextAttemptAt())
			.setNull(INCIDENT_TEXTS.ERROR_CODE)
			.setNull(INCIDENT_TEXTS.SENT_AT)
			.execute();
	}

	/** In the order they were written. */
	public List<IncidentTextsRecord> texts(UUID incidentId) {
		return db.selectFrom(INCIDENT_TEXTS)
			.where(INCIDENT_TEXTS.INCIDENT_ID.eq(incidentId))
			.orderBy(INCIDENT_TEXTS.CREATED_AT, INCIDENT_TEXTS.ID)
			.fetch();
	}

	/** Not started, and pointless now. */
	public void dropPendingTexts(UUID incidentId, String type) {
		db.update(INCIDENT_TEXTS)
			.set(INCIDENT_TEXTS.STATUS, "FAILED")
			.set(INCIDENT_TEXTS.ERROR_CODE, "OUTDATED")
			.setNull(INCIDENT_TEXTS.NEXT_ATTEMPT_AT)
			.where(INCIDENT_TEXTS.INCIDENT_ID.eq(incidentId))
			.and(INCIDENT_TEXTS.TYPE.eq(type))
			.and(INCIDENT_TEXTS.STATUS.eq("PENDING"))
			.execute();
	}

	/** Takes the text that is due longest, out of reach for others until the lease ends; counts the attempt. */
	public Optional<IncidentTextsRecord> claimText(Instant now, Instant leaseUntil) {
		return db.update(INCIDENT_TEXTS)
			.set(INCIDENT_TEXTS.ATTEMPTS, INCIDENT_TEXTS.ATTEMPTS.plus(1))
			.set(INCIDENT_TEXTS.NEXT_ATTEMPT_AT, leaseUntil)
			.where(INCIDENT_TEXTS.ID.eq(DSL.select(INCIDENT_TEXTS.ID)
				.from(INCIDENT_TEXTS)
				.where(INCIDENT_TEXTS.STATUS.eq(DSL.inline("PENDING")))
				.and(INCIDENT_TEXTS.NEXT_ATTEMPT_AT.le(now))
				.orderBy(INCIDENT_TEXTS.NEXT_ATTEMPT_AT, INCIDENT_TEXTS.ID)
				.limit(1)
				.forUpdate()
				.skipLocked()))
			.returning()
			.fetchOptional();
	}

	/** The three ways a claimed text ends; without effect when it was claimed or queued again meanwhile. */
	public void textSent(IncidentTextsRecord claimed, Instant at) {
		db.update(INCIDENT_TEXTS)
			.set(INCIDENT_TEXTS.STATUS, "SENT")
			.set(INCIDENT_TEXTS.SENT_AT, at)
			.setNull(INCIDENT_TEXTS.NEXT_ATTEMPT_AT)
			.setNull(INCIDENT_TEXTS.ERROR_CODE)
			.where(stillClaimed(claimed))
			.execute();
	}

	public void textFailed(IncidentTextsRecord claimed, String errorCode) {
		db.update(INCIDENT_TEXTS)
			.set(INCIDENT_TEXTS.STATUS, "FAILED")
			.set(INCIDENT_TEXTS.ERROR_CODE, errorCode)
			.setNull(INCIDENT_TEXTS.NEXT_ATTEMPT_AT)
			.where(stillClaimed(claimed))
			.execute();
	}

	public void retryText(IncidentTextsRecord claimed, String errorCode, Instant at) {
		db.update(INCIDENT_TEXTS)
			.set(INCIDENT_TEXTS.ERROR_CODE, errorCode)
			.set(INCIDENT_TEXTS.NEXT_ATTEMPT_AT, at)
			.where(stillClaimed(claimed))
			.execute();
	}

	public int purgeTextsCreatedBefore(Instant instant) {
		return db.deleteFrom(INCIDENT_TEXTS).where(INCIDENT_TEXTS.CREATED_AT.lt(instant)).execute();
	}

	private static Condition stillClaimed(IncidentTextsRecord claimed) {
		return INCIDENT_TEXTS.ID.eq(claimed.getId())
			.and(INCIDENT_TEXTS.STATUS.eq("PENDING"))
			.and(INCIDENT_TEXTS.ATTEMPTS.eq(claimed.getAttempts()));
	}

	public record Position(Instant createdAt, UUID id) {
	}

	/** @param oldestOpenAt {@code null} when none is open */
	public record Counts(int open, int inProgress, Instant oldestOpenAt) {
	}

}
