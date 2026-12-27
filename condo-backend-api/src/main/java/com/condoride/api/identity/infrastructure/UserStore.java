package com.condoride.api.identity.infrastructure;

import java.time.Clock;
import java.util.Collection;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import com.condoride.api.identity.domain.User;
import com.condoride.api.identity.domain.User.CalendarDisplay;
import com.condoride.api.identity.domain.User.Role;
import com.condoride.api.identity.domain.User.Status;
import com.condoride.api.identity.domain.User.TimeDisplay;
import com.condoride.jooq.identity.tables.records.UsersRecord;
import org.jooq.DSLContext;

import org.springframework.stereotype.Repository;

import static com.condoride.jooq.identity.Tables.USERS;
import static com.condoride.jooq.identity.Tables.USER_ROLES;

@Repository
public class UserStore {

	private final DSLContext db;

	private final Clock clock;

	UserStore(DSLContext db, Clock clock) {
		this.db = db;
		this.clock = clock;
	}

	public Optional<User> findById(UUID id) {
		return db.selectFrom(USERS).where(USERS.ID.eq(id)).fetchOptional().map(this::toUser);
	}

	/** What sending somebody a message takes, without the roles; unknown ids are left out. */
	public List<Addressee> addressees(Collection<UUID> ids) {
		return db.selectFrom(USERS)
			.where(USERS.ID.in(ids))
			.fetch(row -> new Addressee(row.getId(), row.getPhoneE164(), row.getPreferredLanguage(),
					TimeDisplay.valueOf(row.getTimeDisplay()), CalendarDisplay.valueOf(row.getCalendarDisplay()),
					Status.valueOf(row.getStatus())));
	}

	/** Until the end of the transaction the account is neither closed, erased nor brought back by somebody else. */
	public Optional<User> lock(UUID id) {
		return db.selectFrom(USERS).where(USERS.ID.eq(id)).forUpdate().fetchOptional().map(this::toUser);
	}

	/** Like {@link #lock}. Empty also if the account is erased while this waits: then the number is free. */
	public Optional<User> lockByPhone(String phoneE164) {
		return db.selectFrom(USERS).where(USERS.PHONE_E164.eq(phoneE164)).forNoKeyUpdate().fetchOptional().map(this::toUser);
	}

	public void setStatus(UUID id, Status status) {
		db.update(USERS)
			.set(USERS.STATUS, status.name())
			.set(USERS.UPDATED_AT, clock.instant())
			.set(USERS.VERSION, USERS.VERSION.plus(1))
			.where(USERS.ID.eq(id))
			.execute();
	}

	/** The id stays, because bookings and the ledger refer to it. */
	public void erase(UUID id) {
		db.update(USERS)
			.setNull(USERS.PHONE_E164)
			.setNull(USERS.PHONE_VERIFIED_AT)
			.setNull(USERS.FIRST_NAME)
			.setNull(USERS.LAST_NAME)
			.setNull(USERS.DATE_OF_BIRTH)
			.set(USERS.STATUS, Status.PSEUDONYMISED.name())
			.set(USERS.UPDATED_AT, clock.instant())
			.set(USERS.VERSION, USERS.VERSION.plus(1))
			.where(USERS.ID.eq(id))
			.execute();
	}

	public Optional<User> findByPhone(String phoneE164) {
		return db.selectFrom(USERS).where(USERS.PHONE_E164.eq(phoneE164)).fetchOptional().map(this::toUser);
	}

	/**
	 * Creates a passenger account, or returns the existing one if another request created it concurrently
	 * (the phone number is unique).
	 */
	public User createPassenger(UUID id, String phoneE164, String language) {
		var now = clock.instant();
		int inserted = db.insertInto(USERS)
			.set(USERS.ID, id)
			.set(USERS.PHONE_E164, phoneE164)
			.set(USERS.PHONE_VERIFIED_AT, now)
			.set(USERS.PREFERRED_LANGUAGE, language)
			.set(USERS.TIME_DISPLAY, User.defaultTimeDisplay(language).name())
			.set(USERS.CALENDAR_DISPLAY, User.defaultCalendarDisplay(language).name())
			.set(USERS.CREATED_AT, now)
			.set(USERS.UPDATED_AT, now)
			.onConflict(USERS.PHONE_E164)
			.doNothing()
			.execute();
		if (inserted == 1) {
			db.insertInto(USER_ROLES)
				.set(USER_ROLES.USER_ID, id)
				.set(USER_ROLES.ROLE, Role.PASSENGER.name())
				.set(USER_ROLES.GRANTED_AT, now)
				.execute();
		}
		return findByPhone(phoneE164).orElseThrow();
	}

	public void markPhoneVerified(UUID id) {
		db.update(USERS).set(USERS.PHONE_VERIFIED_AT, clock.instant()).where(USERS.ID.eq(id)).execute();
	}

	/**
	 * Applies a profile change if the stored version still equals {@code expectedVersion}.
	 *
	 * @return the updated user, or empty when the version no longer matches
	 */
	public Optional<User> updateProfile(UUID id, int expectedVersion, String firstName, String lastName,
			String language, TimeDisplay timeDisplay, CalendarDisplay calendarDisplay) {
		int updated = db.update(USERS)
			.set(USERS.FIRST_NAME, firstName)
			.set(USERS.LAST_NAME, lastName)
			.set(USERS.PREFERRED_LANGUAGE, language)
			.set(USERS.TIME_DISPLAY, timeDisplay.name())
			.set(USERS.CALENDAR_DISPLAY, calendarDisplay.name())
			.set(USERS.UPDATED_AT, clock.instant())
			.set(USERS.VERSION, USERS.VERSION.plus(1))
			.where(USERS.ID.eq(id).and(USERS.VERSION.eq(expectedVersion)))
			.execute();
		return updated == 1 ? findById(id) : Optional.empty();
	}

	private User toUser(UsersRecord row) {
		List<Role> roles = db.select(USER_ROLES.ROLE)
			.from(USER_ROLES)
			.where(USER_ROLES.USER_ID.eq(row.getId()))
			.orderBy(USER_ROLES.ROLE)
			.fetch(USER_ROLES.ROLE)
			.stream()
			.map(Role::valueOf)
			.toList();
		return new User(row.getId(), row.getPhoneE164(), row.getFirstName(), row.getLastName(),
				row.getPreferredLanguage(), TimeDisplay.valueOf(row.getTimeDisplay()),
				CalendarDisplay.valueOf(row.getCalendarDisplay()), Status.valueOf(row.getStatus()), row.getVersion(),
				roles);
	}

	public record Addressee(UUID id, String phoneE164, String language, TimeDisplay timeDisplay,
			CalendarDisplay calendarDisplay, Status status) {

		/** Never print the phone number. */
		@Override
		public String toString() {
			return "Addressee[id=" + id + "]";
		}

	}

}
