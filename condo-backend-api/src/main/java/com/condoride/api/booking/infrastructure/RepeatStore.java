package com.condoride.api.booking.infrastructure;

import java.time.Instant;
import java.time.LocalDate;
import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;

import com.condoride.api.booking.application.BookingStatus;
import com.condoride.api.booking.application.RepeatTypes.DayState;
import com.condoride.api.booking.application.RepeatTypes.EndReason;
import com.condoride.api.booking.application.RepeatTypes.MissReason;
import com.condoride.api.booking.application.RepeatTypes.RepeatStatus;
import com.condoride.jooq.booking.tables.records.BookingsRecord;
import com.condoride.jooq.booking.tables.records.RecurringSeatBookingDaysRecord;
import com.condoride.jooq.booking.tables.records.RecurringSeatBookingsRecord;
import org.jooq.Condition;
import org.jooq.DSLContext;

import org.springframework.stereotype.Repository;

import static com.condoride.jooq.booking.Tables.BOOKINGS;
import static com.condoride.jooq.booking.Tables.RECURRING_SEAT_BOOKINGS;
import static com.condoride.jooq.booking.Tables.RECURRING_SEAT_BOOKING_DAYS;

/** Repeating seat bookings, their days without a booking, and the bookings they made. */
@Repository
public class RepeatStore {

	private static final Condition OPEN = RECURRING_SEAT_BOOKINGS.STATUS.ne(RepeatStatus.ENDED.name());

	private static final Condition MISSED = RECURRING_SEAT_BOOKING_DAYS.STATUS.eq(DayState.MISSED.name());

	private final DSLContext db;

	RepeatStore(DSLContext db) {
		this.db = db;
	}

	public void insert(RecurringSeatBookingsRecord repeat) {
		db.insertInto(RECURRING_SEAT_BOOKINGS).set(repeat).execute();
	}

	public Optional<RecurringSeatBookingsRecord> find(UUID id) {
		return db.selectFrom(RECURRING_SEAT_BOOKINGS).where(RECURRING_SEAT_BOOKINGS.ID.eq(id)).fetchOptional();
	}

	/** The one of this passenger on this schedule that has not ended. */
	public Optional<RecurringSeatBookingsRecord> open(UUID passengerId, UUID scheduleId) {
		return db.selectFrom(RECURRING_SEAT_BOOKINGS)
			.where(RECURRING_SEAT_BOOKINGS.PASSENGER_USER_ID.eq(passengerId))
			.and(RECURRING_SEAT_BOOKINGS.SCHEDULE_ID.eq(scheduleId))
			.and(OPEN)
			.fetchOptional();
	}

	/** Not ended, oldest first, like the two below. */
	public List<RecurringSeatBookingsRecord> openOf(UUID passengerId) {
		return open(RECURRING_SEAT_BOOKINGS.PASSENGER_USER_ID.eq(passengerId));
	}

	public List<RecurringSeatBookingsRecord> openOn(UUID scheduleId) {
		return open(RECURRING_SEAT_BOOKINGS.SCHEDULE_ID.eq(scheduleId));
	}

	private List<RecurringSeatBookingsRecord> open(Condition condition) {
		return db.selectFrom(RECURRING_SEAT_BOOKINGS)
			.where(condition)
			.and(OPEN)
			.orderBy(RECURRING_SEAT_BOOKINGS.CREATED_AT, RECURRING_SEAT_BOOKINGS.ID)
			.fetch();
	}

	/** What the hourly round looks at, oldest first: not ended, or ended by the passenger with bookings still to come. */
	public List<UUID> toTend(Instant now) {
		Condition leftOver = RECURRING_SEAT_BOOKINGS.END_REASON.eq(EndReason.PASSENGER.name())
			.and(RECURRING_SEAT_BOOKINGS.ID.in(db.select(BOOKINGS.RECURRING_SEAT_BOOKING_ID)
				.from(BOOKINGS)
				.where(BOOKINGS.RECURRING_SEAT_BOOKING_ID.isNotNull())
				.and(BOOKINGS.STATUS.eq(BookingStatus.CONFIRMED.name()))
				.and(BOOKINGS.PICKUP_AT.gt(now))));
		return db.select(RECURRING_SEAT_BOOKINGS.ID)
			.from(RECURRING_SEAT_BOOKINGS)
			.where(OPEN.or(leftOver))
			.orderBy(RECURRING_SEAT_BOOKINGS.CREATED_AT, RECURRING_SEAT_BOOKINGS.ID)
			.fetch(RECURRING_SEAT_BOOKINGS.ID);
	}

	/** Of these schedules, the ones the passenger repeats. */
	public Set<UUID> schedulesRepeated(UUID passengerId, Collection<UUID> scheduleIds) {
		return db.select(RECURRING_SEAT_BOOKINGS.SCHEDULE_ID)
			.from(RECURRING_SEAT_BOOKINGS)
			.where(RECURRING_SEAT_BOOKINGS.PASSENGER_USER_ID.eq(passengerId))
			.and(RECURRING_SEAT_BOOKINGS.SCHEDULE_ID.in(scheduleIds))
			.and(OPEN)
			.fetchSet(RECURRING_SEAT_BOOKINGS.SCHEDULE_ID);
	}

	/** Writes what can change and raises the version, in the record too. The passenger must be locked. */
	public void update(RecurringSeatBookingsRecord repeat, Instant now) {
		repeat.setUpdatedAt(now).setVersion(repeat.getVersion() + 1);
		db.update(RECURRING_SEAT_BOOKINGS)
			.set(RECURRING_SEAT_BOOKINGS.DAYS_OF_WEEK, repeat.getDaysOfWeek())
			.set(RECURRING_SEAT_BOOKINGS.VALID_UNTIL, repeat.getValidUntil())
			.set(RECURRING_SEAT_BOOKINGS.AGREED_DEPARTURE_TIME, repeat.getAgreedDepartureTime())
			.set(RECURRING_SEAT_BOOKINGS.AGREED_PAYABLE_MINOR, repeat.getAgreedPayableMinor())
			.set(RECURRING_SEAT_BOOKINGS.CURRENCY, repeat.getCurrency())
			.set(RECURRING_SEAT_BOOKINGS.STATUS, repeat.getStatus())
			.set(RECURRING_SEAT_BOOKINGS.PAUSE_REASON, repeat.getPauseReason())
			.set(RECURRING_SEAT_BOOKINGS.END_REASON, repeat.getEndReason())
			.set(RECURRING_SEAT_BOOKINGS.CONSECUTIVE_NO_SHOWS, repeat.getConsecutiveNoShows())
			.set(RECURRING_SEAT_BOOKINGS.UPDATED_AT, now)
			.set(RECURRING_SEAT_BOOKINGS.VERSION, repeat.getVersion())
			.where(RECURRING_SEAT_BOOKINGS.ID.eq(repeat.getId()))
			.execute();
	}

	/** Not a change the passenger made or sees, so the version stays. */
	public void setNoShows(UUID id, int inARow) {
		db.update(RECURRING_SEAT_BOOKINGS)
			.set(RECURRING_SEAT_BOOKINGS.CONSECUTIVE_NO_SHOWS, (short) inARow)
			.where(RECURRING_SEAT_BOOKINGS.ID.eq(id))
			.execute();
	}

	// ------------------------------------------------------------------------------------------------ days

	/** Days without a booking from this one on. */
	public Map<LocalDate, RecurringSeatBookingDaysRecord> days(UUID id, LocalDate from) {
		return db.selectFrom(RECURRING_SEAT_BOOKING_DAYS)
			.where(RECURRING_SEAT_BOOKING_DAYS.RECURRING_SEAT_BOOKING_ID.eq(id))
			.and(RECURRING_SEAT_BOOKING_DAYS.OCCURRENCE_DATE.ge(from))
			.fetchMap(RECURRING_SEAT_BOOKING_DAYS.OCCURRENCE_DATE);
	}

	public boolean skipped(UUID id, LocalDate day) {
		return db.fetchExists(RECURRING_SEAT_BOOKING_DAYS,
				day(id, day).and(RECURRING_SEAT_BOOKING_DAYS.STATUS.eq(DayState.SKIPPED.name())));
	}

	public void skip(UUID id, LocalDate day, Instant now) {
		db.insertInto(RECURRING_SEAT_BOOKING_DAYS)
			.set(new RecurringSeatBookingDaysRecord().setRecurringSeatBookingId(id)
				.setOccurrenceDate(day)
				.setStatus(DayState.SKIPPED.name())
				.setCreatedAt(now))
			.onConflict(RECURRING_SEAT_BOOKING_DAYS.RECURRING_SEAT_BOOKING_ID, RECURRING_SEAT_BOOKING_DAYS.OCCURRENCE_DATE)
			.doUpdate()
			.set(RECURRING_SEAT_BOOKING_DAYS.STATUS, DayState.SKIPPED.name())
			.setNull(RECURRING_SEAT_BOOKING_DAYS.REASON)
			.setNull(RECURRING_SEAT_BOOKING_DAYS.NOTIFIED_AT)
			.execute();
	}

	public void unskip(UUID id, LocalDate day) {
		db.deleteFrom(RECURRING_SEAT_BOOKING_DAYS)
			.where(day(id, day))
			.and(RECURRING_SEAT_BOOKING_DAYS.STATUS.eq(DayState.SKIPPED.name()))
			.execute();
	}

	/**
	 * A day that is missed already keeps when the passenger was told.
	 *
	 * @param notifiedAt when the passenger knows without a message, else {@code null}
	 */
	public void miss(UUID id, LocalDate day, MissReason reason, Instant notifiedAt, Instant now) {
		db.insertInto(RECURRING_SEAT_BOOKING_DAYS)
			.set(new RecurringSeatBookingDaysRecord().setRecurringSeatBookingId(id)
				.setOccurrenceDate(day)
				.setStatus(DayState.MISSED.name())
				.setReason(reason.name())
				.setNotifiedAt(notifiedAt)
				.setCreatedAt(now))
			.onConflict(RECURRING_SEAT_BOOKING_DAYS.RECURRING_SEAT_BOOKING_ID, RECURRING_SEAT_BOOKING_DAYS.OCCURRENCE_DATE)
			.doUpdate()
			.set(RECURRING_SEAT_BOOKING_DAYS.REASON, reason.name())
			.where(MISSED)
			.execute();
	}

	/** The day is booked after all. @return whether the passenger had been told that it is not */
	public boolean booked(UUID id, LocalDate day) {
		return db.deleteFrom(RECURRING_SEAT_BOOKING_DAYS)
			.where(day(id, day))
			.and(MISSED)
			.returning()
			.fetch()
			.stream()
			.anyMatch(row -> row.getNotifiedAt() != null);
	}

	/** Missed days the passenger has not been told of, soonest first. */
	public List<LocalDate> untold(UUID id) {
		return db.select(RECURRING_SEAT_BOOKING_DAYS.OCCURRENCE_DATE)
			.from(RECURRING_SEAT_BOOKING_DAYS)
			.where(RECURRING_SEAT_BOOKING_DAYS.RECURRING_SEAT_BOOKING_ID.eq(id))
			.and(MISSED)
			.and(RECURRING_SEAT_BOOKING_DAYS.NOTIFIED_AT.isNull())
			.orderBy(RECURRING_SEAT_BOOKING_DAYS.OCCURRENCE_DATE)
			.fetch(RECURRING_SEAT_BOOKING_DAYS.OCCURRENCE_DATE);
	}

	/** The passenger knows of every day that is missed now. */
	public void told(UUID id, Instant now) {
		db.update(RECURRING_SEAT_BOOKING_DAYS)
			.set(RECURRING_SEAT_BOOKING_DAYS.NOTIFIED_AT, now)
			.where(RECURRING_SEAT_BOOKING_DAYS.RECURRING_SEAT_BOOKING_ID.eq(id))
			.and(MISSED)
			.and(RECURRING_SEAT_BOOKING_DAYS.NOTIFIED_AT.isNull())
			.execute();
	}

	private static Condition day(UUID id, LocalDate day) {
		return RECURRING_SEAT_BOOKING_DAYS.RECURRING_SEAT_BOOKING_ID.eq(id)
			.and(RECURRING_SEAT_BOOKING_DAYS.OCCURRENCE_DATE.eq(day));
	}

	// ------------------------------------------------------------------------------------------------ bookings

	/** The passenger's active booking on each of these rides that has one, by ride id, however it was made. */
	public Map<UUID, BookingsRecord> active(UUID passengerId, Collection<UUID> rideIds) {
		return rideIds.isEmpty() ? Map.of() : db.selectFrom(BOOKINGS)
			.where(BOOKINGS.RIDE_ID.in(rideIds))
			.and(BOOKINGS.BOOKER_USER_ID.eq(passengerId))
			.and(BOOKINGS.STATUS.in(BookingStatus.ACTIVE.stream().map(Enum::name).toList()))
			.fetchMap(BOOKINGS.RIDE_ID);
	}

	/** Bookings it made that are still to come, soonest first. */
	public List<BookingsRecord> confirmedOf(UUID id, Instant now) {
		return db.selectFrom(BOOKINGS)
			.where(BOOKINGS.RECURRING_SEAT_BOOKING_ID.eq(id))
			.and(BOOKINGS.STATUS.eq(BookingStatus.CONFIRMED.name()))
			.and(BOOKINGS.PICKUP_AT.gt(now))
			.orderBy(BOOKINGS.PICKUP_AT, BOOKINGS.ID)
			.fetch();
	}

}
