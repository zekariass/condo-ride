package com.condoride.api.identity.infrastructure;

import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import com.condoride.api.identity.domain.StaffUser;
import com.condoride.jooq.identity.tables.records.StaffRoleAssignmentsRecord;
import com.condoride.jooq.identity.tables.records.StaffUsersRecord;
import org.jooq.DSLContext;
import org.jooq.impl.DSL;

import org.springframework.stereotype.Repository;

import static com.condoride.jooq.identity.Tables.STAFF_ROLE_ASSIGNMENTS;
import static com.condoride.jooq.identity.Tables.STAFF_SESSIONS;
import static com.condoride.jooq.identity.Tables.STAFF_USERS;

@Repository
public class StaffUserStore {

	private final DSLContext db;

	StaffUserStore(DSLContext db) {
		this.db = db;
	}

	/** Case-insensitive ({@code citext}). */
	public Optional<StaffUser> findByEmail(String email) {
		return db.selectFrom(STAFF_USERS).where(STAFF_USERS.EMAIL.eq(email)).fetchOptional().map(StaffUserStore::toStaff);
	}

	public Optional<StaffUser> findById(UUID id) {
		return db.selectFrom(STAFF_USERS).where(STAFF_USERS.ID.eq(id)).fetchOptional().map(StaffUserStore::toStaff);
	}

	/** Locks the row so concurrent MFA attempts see each other's accepted time step. */
	public Optional<StaffUser> lock(UUID id) {
		return db.selectFrom(STAFF_USERS)
			.where(STAFF_USERS.ID.eq(id))
			.forUpdate()
			.fetchOptional()
			.map(StaffUserStore::toStaff);
	}

	public boolean any() {
		return db.fetchExists(STAFF_USERS);
	}

	/** Serialises bootstrap across instances for the rest of the transaction. */
	public void lockForBootstrap() {
		db.select(DSL.field("pg_advisory_xact_lock(hashtext('identity.staff_bootstrap'))")).fetch();
	}

	public void insert(UUID id, String email, String fullName, String passwordHash, Instant now) {
		db.insertInto(STAFF_USERS)
			.set(STAFF_USERS.ID, id)
			.set(STAFF_USERS.EMAIL, email)
			.set(STAFF_USERS.FULL_NAME, fullName)
			.set(STAFF_USERS.PASSWORD_HASH, passwordHash)
			.set(STAFF_USERS.STATUS, StaffUser.Status.ACTIVE.name())
			.set(STAFF_USERS.CREATED_AT, now)
			.set(STAFF_USERS.UPDATED_AT, now)
			.execute();
	}

	public void grantRole(UUID staffId, String role, String scopeType, UUID scopeId) {
		db.insertInto(STAFF_ROLE_ASSIGNMENTS)
			.set(STAFF_ROLE_ASSIGNMENTS.STAFF_ID, staffId)
			.set(STAFF_ROLE_ASSIGNMENTS.ROLE, role)
			.set(STAFF_ROLE_ASSIGNMENTS.SCOPE_TYPE, scopeType)
			.set(STAFF_ROLE_ASSIGNMENTS.SCOPE_ID, scopeId)
			.onConflictDoNothing()
			.execute();
	}

	/** Ordered by role, then scope. */
	public List<StaffRoleAssignmentsRecord> roles(UUID staffId) {
		return db.selectFrom(STAFF_ROLE_ASSIGNMENTS)
			.where(STAFF_ROLE_ASSIGNMENTS.STAFF_ID.eq(staffId))
			.orderBy(STAFF_ROLE_ASSIGNMENTS.ROLE, STAFF_ROLE_ASSIGNMENTS.SCOPE_TYPE, STAFF_ROLE_ASSIGNMENTS.SCOPE_ID)
			.fetch();
	}

	public void updatePasswordHash(UUID id, String passwordHash, Instant now) {
		db.update(STAFF_USERS)
			.set(STAFF_USERS.PASSWORD_HASH, passwordHash)
			.set(STAFF_USERS.UPDATED_AT, now)
			.where(STAFF_USERS.ID.eq(id))
			.execute();
	}

	public void completeMfaEnrolment(UUID id, byte[] totpSecretEnc, long acceptedStep, Instant now) {
		db.update(STAFF_USERS)
			.set(STAFF_USERS.TOTP_SECRET_ENC, totpSecretEnc)
			.set(STAFF_USERS.MFA_ENROLLED_AT, now)
			.set(STAFF_USERS.TOTP_LAST_STEP, acceptedStep)
			.set(STAFF_USERS.UPDATED_AT, now)
			.where(STAFF_USERS.ID.eq(id))
			.execute();
	}

	public void recordTotpStep(UUID id, long acceptedStep) {
		db.update(STAFF_USERS).set(STAFF_USERS.TOTP_LAST_STEP, acceptedStep).where(STAFF_USERS.ID.eq(id)).execute();
	}

	public void markSignedIn(UUID id, Instant now) {
		db.update(STAFF_USERS).set(STAFF_USERS.LAST_SIGNED_IN_AT, now).where(STAFF_USERS.ID.eq(id)).execute();
	}

	/** One query per {@code /admin/v1} request: the session is open and its staff member is active. */
	public boolean hasActiveSession(UUID staffId, UUID sessionId, Instant now) {
		return db.fetchExists(db.selectOne()
			.from(STAFF_SESSIONS)
			.join(STAFF_USERS)
			.on(STAFF_USERS.ID.eq(STAFF_SESSIONS.STAFF_ID))
			.where(STAFF_SESSIONS.ID.eq(sessionId))
			.and(STAFF_SESSIONS.STAFF_ID.eq(staffId))
			.and(STAFF_SESSIONS.REVOKED_AT.isNull())
			.and(STAFF_SESSIONS.EXPIRES_AT.gt(now))
			.and(STAFF_USERS.STATUS.eq(StaffUser.Status.ACTIVE.name())));
	}

	public void insertSession(UUID id, UUID staffId, Instant expiresAt, String ip, String userAgent, Instant now) {
		db.insertInto(STAFF_SESSIONS)
			.set(STAFF_SESSIONS.ID, id)
			.set(STAFF_SESSIONS.STAFF_ID, staffId)
			.set(STAFF_SESSIONS.CREATED_AT, now)
			.set(STAFF_SESSIONS.EXPIRES_AT, expiresAt)
			.set(STAFF_SESSIONS.IP, ip)
			.set(STAFF_SESSIONS.USER_AGENT, userAgent)
			.execute();
	}

	/** @return whether an open session was revoked */
	public boolean revokeSession(UUID sessionId, UUID staffId, Instant now) {
		return db.update(STAFF_SESSIONS)
			.set(STAFF_SESSIONS.REVOKED_AT, now)
			.where(STAFF_SESSIONS.ID.eq(sessionId))
			.and(STAFF_SESSIONS.STAFF_ID.eq(staffId))
			.and(STAFF_SESSIONS.REVOKED_AT.isNull())
			.execute() == 1;
	}

	/** Retention: sessions that ended (expired) before {@code cutoff}. */
	public int purgeSessionsExpiredBefore(Instant cutoff) {
		return db.deleteFrom(STAFF_SESSIONS).where(STAFF_SESSIONS.EXPIRES_AT.lt(cutoff)).execute();
	}

	private static StaffUser toStaff(StaffUsersRecord row) {
		return new StaffUser(row.getId(), row.getEmail(), row.getFullName(), row.getPasswordHash(),
				row.getTotpSecretEnc(), StaffUser.Status.valueOf(row.getStatus()), row.getMfaEnrolledAt(),
				row.getTotpLastStep());
	}

}
