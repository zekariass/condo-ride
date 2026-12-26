package com.condoride.api.identity.infrastructure;

import java.time.Instant;
import java.util.Collection;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.function.Function;

import com.condoride.api.identity.domain.User.Role;
import org.jooq.DSLContext;

import org.springframework.stereotype.Repository;

import static com.condoride.jooq.identity.Tables.STAFF_USERS;
import static com.condoride.jooq.identity.Tables.REFRESH_TOKENS;
import static com.condoride.jooq.identity.Tables.USERS;
import static com.condoride.jooq.identity.Tables.USER_DEVICES;
import static com.condoride.jooq.identity.Tables.USER_ROLES;

/** Lookups behind {@link com.condoride.api.identity.application.AccountDirectory}. */
@Repository
public class AccountDirectoryStore {

	private final DSLContext db;

	AccountDirectoryStore(DSLContext db) {
		this.db = db;
	}

	public <T> Map<UUID, T> users(Collection<UUID> ids, Function<UserRow, T> mapper) {
		return db.select(USERS.ID, USERS.PHONE_E164, USERS.FIRST_NAME, USERS.LAST_NAME)
			.from(USERS)
			.where(USERS.ID.in(ids))
			.fetchMap(USERS.ID, row -> mapper.apply(new UserRow(row.value2(), row.value3(), row.value4())));
	}

	public Optional<UUID> userIdByPhone(String phoneE164) {
		return db.select(USERS.ID).from(USERS).where(USERS.PHONE_E164.eq(phoneE164)).fetchOptional(USERS.ID);
	}

	public Set<UUID> userIdsByPhoneEnding(String digits) {
		return db.select(USERS.ID).from(USERS).where(USERS.PHONE_E164.endsWith(digits)).fetchSet(USERS.ID);
	}

	public Optional<Instant> createdAt(UUID userId) {
		return db.select(USERS.CREATED_AT).from(USERS).where(USERS.ID.eq(userId)).fetchOptional(USERS.CREATED_AT);
	}

	public boolean shareDevice(UUID one, UUID other) {
		return db.fetchExists(db.select(USER_DEVICES.DEVICE_ID)
			.from(USER_DEVICES)
			.where(USER_DEVICES.USER_ID.eq(one))
			.intersect(db.select(USER_DEVICES.DEVICE_ID).from(USER_DEVICES).where(USER_DEVICES.USER_ID.eq(other))))
				|| db.fetchExists(db.select(REFRESH_TOKENS.DEVICE_ID)
					.from(REFRESH_TOKENS)
					.where(REFRESH_TOKENS.USER_ID.eq(one))
					.intersect(db.select(REFRESH_TOKENS.DEVICE_ID)
						.from(REFRESH_TOKENS)
						.where(REFRESH_TOKENS.USER_ID.eq(other))));
	}

	public Map<UUID, String> staffNames(Collection<UUID> ids) {
		return db.select(STAFF_USERS.ID, STAFF_USERS.FULL_NAME)
			.from(STAFF_USERS)
			.where(STAFF_USERS.ID.in(ids))
			.fetchMap(STAFF_USERS.ID, STAFF_USERS.FULL_NAME);
	}

	public void grantDriverRole(UUID userId, Instant now) {
		db.insertInto(USER_ROLES)
			.set(USER_ROLES.USER_ID, userId)
			.set(USER_ROLES.ROLE, Role.DRIVER.name())
			.set(USER_ROLES.GRANTED_AT, now)
			.onConflictDoNothing()
			.execute();
	}

	/** Holds the full phone number: mask it before it leaves identity. */
	public record UserRow(String phoneE164, String firstName, String lastName) {

		@Override
		public String toString() {
			return "UserRow[]";
		}

	}

}
