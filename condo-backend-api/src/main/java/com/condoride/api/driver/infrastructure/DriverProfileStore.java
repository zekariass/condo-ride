package com.condoride.api.driver.infrastructure;

import java.time.Clock;
import java.time.Instant;
import java.util.Collection;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;

import com.condoride.api.driver.domain.DocumentType;
import com.condoride.api.driver.domain.DriverProfile;
import com.condoride.api.driver.domain.DriverStatus;
import com.condoride.jooq.driver.tables.records.DriverProfilesRecord;
import org.jooq.Condition;
import org.jooq.DSLContext;
import org.jooq.Field;
import org.jooq.TableField;
import org.jooq.impl.DSL;

import org.springframework.stereotype.Repository;

import static com.condoride.jooq.driver.Tables.DRIVER_PROFILES;

@Repository
public class DriverProfileStore {

	/** Sort position of applications that were never submitted: after every submitted one. */
	public static final Instant NOT_SUBMITTED = Instant.parse("9999-12-31T00:00:00Z");

	private final DSLContext db;

	private final Clock clock;

	DriverProfileStore(DSLContext db, Clock clock) {
		this.db = db;
		this.clock = clock;
	}

	/** @return {@code false} when the user already has a profile */
	public boolean insert(UUID userId, String operatorType, String firstName, String lastName) {
		Instant now = clock.instant();
		return db.insertInto(DRIVER_PROFILES)
			.set(DRIVER_PROFILES.USER_ID, userId)
			.set(DRIVER_PROFILES.OPERATOR_TYPE, operatorType)
			.set(DRIVER_PROFILES.VERIFICATION_STATUS, DriverStatus.APPLICANT.name())
			.set(DRIVER_PROFILES.FIRST_NAME, firstName)
			.set(DRIVER_PROFILES.LAST_NAME, lastName)
			.set(DRIVER_PROFILES.CREATED_AT, now)
			.set(DRIVER_PROFILES.UPDATED_AT, now)
			.onConflict(DRIVER_PROFILES.USER_ID)
			.doNothing()
			.execute() == 1;
	}

	public Optional<DriverProfile> find(UUID userId) {
		return db.selectFrom(DRIVER_PROFILES)
			.where(DRIVER_PROFILES.USER_ID.eq(userId))
			.fetchOptional(DriverProfileStore::toProfile);
	}

	/** Unknown ids are left out. */
	public List<DriverProfile> findAll(Collection<UUID> userIds) {
		return db.selectFrom(DRIVER_PROFILES)
			.where(DRIVER_PROFILES.USER_ID.in(userIds))
			.fetch(DriverProfileStore::toProfile);
	}

	/** Every change of a profile or its documents holds this lock, so driver and officers take turns. */
	public Optional<DriverProfile> lock(UUID userId) {
		return db.selectFrom(DRIVER_PROFILES)
			.where(DRIVER_PROFILES.USER_ID.eq(userId))
			.forUpdate()
			.fetchOptional(DriverProfileStore::toProfile);
	}

	public void updateDetails(UUID userId, String firstName, String lastName, String licenceGrade) {
		db.update(DRIVER_PROFILES)
			.set(DRIVER_PROFILES.FIRST_NAME, firstName)
			.set(DRIVER_PROFILES.LAST_NAME, lastName)
			.set(DRIVER_PROFILES.LICENCE_GRADE, licenceGrade)
			.set(DRIVER_PROFILES.UPDATED_AT, clock.instant())
			.set(DRIVER_PROFILES.VERSION, DRIVER_PROFILES.VERSION.plus(1))
			.where(DRIVER_PROFILES.USER_ID.eq(userId))
			.execute();
	}

	public void updateStatus(DriverProfile profile) {
		db.update(DRIVER_PROFILES)
			.set(DRIVER_PROFILES.VERIFICATION_STATUS, profile.status().name())
			.set(DRIVER_PROFILES.REVIEW_NOTE, profile.reviewNote())
			.set(DRIVER_PROFILES.SUSPENSION_REASON, profile.suspensionReason())
			.set(DRIVER_PROFILES.SUBMITTED_AT, profile.submittedAt())
			.set(DRIVER_PROFILES.APPROVED_AT, profile.approvedAt())
			.set(DRIVER_PROFILES.UPDATED_AT, clock.instant())
			.set(DRIVER_PROFILES.VERSION, DRIVER_PROFILES.VERSION.plus(1))
			.where(DRIVER_PROFILES.USER_ID.eq(profile.userId()))
			.execute();
	}

	/** What identifies the person; that somebody applied stays. */
	public void forget(UUID userId) {
		db.update(DRIVER_PROFILES)
			.setNull(DRIVER_PROFILES.FIRST_NAME)
			.setNull(DRIVER_PROFILES.LAST_NAME)
			.setNull(DRIVER_PROFILES.LICENCE_GRADE)
			.setNull(DRIVER_PROFILES.LICENCE_NUMBER_HASH)
			.setNull(DRIVER_PROFILES.NATIONAL_ID_HASH)
			.setNull(DRIVER_PROFILES.REVIEW_NOTE)
			.where(DRIVER_PROFILES.USER_ID.eq(userId))
			.execute();
	}

	public void setNumberHash(UUID userId, DocumentType type, String hash) {
		db.update(DRIVER_PROFILES)
			.set(hashColumn(type), hash)
			.set(DRIVER_PROFILES.UPDATED_AT, clock.instant())
			.where(DRIVER_PROFILES.USER_ID.eq(userId))
			.execute();
	}

	public boolean numberHeldByAnother(UUID userId, DocumentType type, String hash) {
		return db.fetchExists(DRIVER_PROFILES, hashColumn(type).eq(hash).and(DRIVER_PROFILES.USER_ID.ne(userId)));
	}

	public List<UUID> idsByStatus(DriverStatus status) {
		return db.select(DRIVER_PROFILES.USER_ID)
			.from(DRIVER_PROFILES)
			.where(DRIVER_PROFILES.VERIFICATION_STATUS.eq(status.name()))
			.orderBy(DRIVER_PROFILES.USER_ID)
			.fetch(DRIVER_PROFILES.USER_ID);
	}

	/** Every status, also those without drivers. */
	public Map<DriverStatus, Integer> counts() {
		Map<DriverStatus, Integer> counts = new EnumMap<>(DriverStatus.class);
		for (DriverStatus status : DriverStatus.values()) {
			counts.put(status, 0);
		}
		db.select(DRIVER_PROFILES.VERIFICATION_STATUS, DSL.count())
			.from(DRIVER_PROFILES)
			.groupBy(DRIVER_PROFILES.VERIFICATION_STATUS)
			.forEach(row -> counts.put(DriverStatus.valueOf(row.value1()), row.value2()));
		return counts;
	}

	/**
	 * Oldest submission first.
	 *
	 * @param name part of the name, or {@code null}
	 * @param userId matches this driver as an alternative to the name (a phone number that was looked up)
	 * @param after the last row of the previous page, or {@code null}
	 */
	public List<DriverProfile> search(DriverStatus status, String name, UUID userId, Position after, int limit) {
		Field<Instant> position = DSL.coalesce(DRIVER_PROFILES.SUBMITTED_AT, DSL.val(NOT_SUBMITTED));
		Condition condition = DSL.noCondition();
		if (status != null) {
			condition = condition.and(DRIVER_PROFILES.VERIFICATION_STATUS.eq(status.name()));
		}
		if (name != null) {
			Condition match = DSL.concatWs(" ", DRIVER_PROFILES.FIRST_NAME, DRIVER_PROFILES.LAST_NAME)
				.containsIgnoreCase(name);
			condition = condition.and(userId == null ? match : match.or(DRIVER_PROFILES.USER_ID.eq(userId)));
		}
		if (after != null) {
			condition = condition.and(DSL.row(position, DRIVER_PROFILES.USER_ID)
				.gt(DSL.val(after.submittedAt()), DSL.val(after.userId())));
		}
		return db.selectFrom(DRIVER_PROFILES)
			.where(condition)
			.orderBy(position, DRIVER_PROFILES.USER_ID)
			.limit(limit)
			.fetch(DriverProfileStore::toProfile);
	}

	/** @param name part of the name */
	public Set<UUID> idsByName(String name) {
		return db.select(DRIVER_PROFILES.USER_ID)
			.from(DRIVER_PROFILES)
			.where(DSL.concatWs(" ", DRIVER_PROFILES.FIRST_NAME, DRIVER_PROFILES.LAST_NAME).containsIgnoreCase(name))
			.fetchSet(DRIVER_PROFILES.USER_ID);
	}

	private static TableField<DriverProfilesRecord, String> hashColumn(DocumentType type) {
		return switch (type) {
			case DRIVING_LICENCE -> DRIVER_PROFILES.LICENCE_NUMBER_HASH;
			case NATIONAL_ID -> DRIVER_PROFILES.NATIONAL_ID_HASH;
			default -> throw new IllegalArgumentException(type + " has no identifying number");
		};
	}

	private static DriverProfile toProfile(DriverProfilesRecord row) {
		return new DriverProfile(row.getUserId(), row.getOperatorType(),
				DriverStatus.valueOf(row.getVerificationStatus()), row.getFirstName(), row.getLastName(),
				row.getLicenceGrade(), row.getReviewNote(), row.getSuspensionReason(), row.getSubmittedAt(),
				row.getApprovedAt());
	}

	/** A place in the review queue. */
	public record Position(Instant submittedAt, UUID userId) {

		public static Position of(DriverProfile profile) {
			return new Position(profile.submittedAt() == null ? NOT_SUBMITTED : profile.submittedAt(), profile.userId());
		}

	}

}
