package com.condoride.api.booking.infrastructure;

import java.time.Instant;
import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

import com.condoride.api.booking.application.BookingStatus;
import com.condoride.api.booking.application.BookingTypes.CancelledBy;
import com.condoride.api.booking.application.RideBookings.Confirmed;
import com.condoride.jooq.booking.tables.records.BookingSegmentAllocationsRecord;
import com.condoride.jooq.booking.tables.records.BookingStatusHistoryRecord;
import com.condoride.jooq.booking.tables.records.BookingsRecord;
import org.jooq.Condition;
import org.jooq.DSLContext;
import org.jooq.impl.DSL;

import org.springframework.stereotype.Repository;

import static com.condoride.jooq.booking.Tables.BOOKINGS;
import static com.condoride.jooq.booking.Tables.BOOKING_SEGMENT_ALLOCATIONS;
import static com.condoride.jooq.booking.Tables.BOOKING_STATUS_HISTORY;

/** Bookings with their seat allocations and history. */
@Repository
public class BookingStore {

	private static final Condition ACTIVE = BOOKINGS.STATUS.in(names(BookingStatus.ACTIVE));

	private final DSLContext db;

	BookingStore(DSLContext db) {
		this.db = db;
	}

	/** Until the transaction ends, no other transaction can hold this passenger's lock. */
	public void lockPassenger(UUID passengerId) {
		db.execute("SELECT pg_advisory_xact_lock(hashtextextended(?, 0))", "booking.passenger:" + passengerId);
	}

	/** @return {@code false} when the code is taken; the transaction stays usable */
	public boolean insert(BookingsRecord booking) {
		return db.insertInto(BOOKINGS).set(booking).onConflict(BOOKINGS.CODE).doNothing().execute() == 1;
	}

	public void insertAllocations(BookingsRecord booking, List<Integer> segments) {
		db.batchInsert(segments.stream()
			.map(segment -> new BookingSegmentAllocationsRecord().setBookingId(booking.getId())
				.setRideId(booking.getRideId())
				.setSegmentSeq(segment.shortValue())
				.setSeats(booking.getSeats())
				.setStatus("ACTIVE")
				.setCreatedAt(booking.getCreatedAt()))
			.toList()).execute();
	}

	public void insertHistory(BookingStatusHistoryRecord entry) {
		db.insertInto(BOOKING_STATUS_HISTORY).set(entry).execute();
	}

	public Optional<BookingsRecord> find(UUID id) {
		return db.selectFrom(BOOKINGS).where(BOOKINGS.ID.eq(id)).fetchOptional();
	}

	public boolean quoteUsed(UUID quoteId) {
		return db.fetchExists(BOOKINGS, BOOKINGS.FARE_QUOTE_ID.eq(quoteId));
	}

	public boolean exists(UUID rideId, UUID passengerId) {
		return db.fetchExists(BOOKINGS, BOOKINGS.RIDE_ID.eq(rideId).and(BOOKINGS.BOOKER_USER_ID.eq(passengerId)));
	}

	public boolean hasActive(UUID rideId, UUID passengerId) {
		return db.fetchExists(BOOKINGS,
				BOOKINGS.RIDE_ID.eq(rideId).and(BOOKINGS.BOOKER_USER_ID.eq(passengerId)).and(ACTIVE));
	}

	/** Whether the passenger is on a ride at any moment between the two. */
	public boolean hasActiveBetween(UUID passengerId, Instant from, Instant to) {
		return db.fetchExists(BOOKINGS, BOOKINGS.BOOKER_USER_ID.eq(passengerId)
			.and(ACTIVE)
			.and(BOOKINGS.PICKUP_AT.lt(to))
			.and(BOOKINGS.DROPOFF_AT.gt(from)));
	}

	public List<BookingsRecord> activeOn(UUID rideId) {
		return db.selectFrom(BOOKINGS).where(BOOKINGS.RIDE_ID.eq(rideId)).and(ACTIVE).orderBy(BOOKINGS.ID).fetch();
	}

	/**
	 * Upcoming: active and not past the planned drop-off, or on board; soonest first. Past: everything else, newest
	 * first.
	 *
	 * @param after the last row of the previous page, or {@code null}
	 */
	public List<BookingsRecord> page(UUID passengerId, boolean upcoming, Instant now, Position after, int limit) {
		Condition open = BOOKINGS.STATUS.eq(BookingStatus.BOARDED.name()).or(ACTIVE.and(BOOKINGS.DROPOFF_AT.ge(now)));
		Condition condition = BOOKINGS.BOOKER_USER_ID.eq(passengerId).and(upcoming ? open : DSL.not(open));
		if (after != null) {
			var position = DSL.row(BOOKINGS.PICKUP_AT, BOOKINGS.ID);
			condition = condition
				.and(upcoming ? position.gt(after.pickupAt(), after.id()) : position.lt(after.pickupAt(), after.id()));
		}
		return db.selectFrom(BOOKINGS)
			.where(condition)
			.orderBy(upcoming ? List.of(BOOKINGS.PICKUP_AT.asc(), BOOKINGS.ID.asc())
					: List.of(BOOKINGS.PICKUP_AT.desc(), BOOKINGS.ID.desc()))
			.limit(limit)
			.fetch();
	}

	/** @return {@code false} when the booking is not in {@code from} any more; nothing changed then */
	public boolean cancel(UUID id, BookingStatus from, CancelledBy by, String reason, Instant now) {
		return db.update(BOOKINGS)
			.set(BOOKINGS.STATUS, BookingStatus.CANCELLED.name())
			.set(BOOKINGS.CANCELLED_AT, now)
			.set(BOOKINGS.CANCELLED_BY_TYPE, by.name())
			.set(BOOKINGS.CANCEL_REASON, reason)
			.set(BOOKINGS.VERSION, BOOKINGS.VERSION.plus(1))
			.where(BOOKINGS.ID.eq(id))
			.and(BOOKINGS.STATUS.eq(from.name()))
			.execute() == 1;
	}

	/** @return {@code false} when the booking is not in {@code from} any more; nothing changed then */
	public boolean expire(UUID id, BookingStatus from) {
		return db.update(BOOKINGS)
			.set(BOOKINGS.STATUS, BookingStatus.EXPIRED.name())
			.set(BOOKINGS.VERSION, BOOKINGS.VERSION.plus(1))
			.where(BOOKINGS.ID.eq(id))
			.and(BOOKINGS.STATUS.eq(from.name()))
			.execute() == 1;
	}

	/** @return the rows that were still ACTIVE */
	public List<BookingSegmentAllocationsRecord> releaseAllocations(UUID bookingId, Instant now) {
		return db.update(BOOKING_SEGMENT_ALLOCATIONS)
			.set(BOOKING_SEGMENT_ALLOCATIONS.STATUS, "RELEASED")
			.set(BOOKING_SEGMENT_ALLOCATIONS.RELEASED_AT, now)
			.where(BOOKING_SEGMENT_ALLOCATIONS.BOOKING_ID.eq(bookingId))
			.and(BOOKING_SEGMENT_ALLOCATIONS.STATUS.eq("ACTIVE"))
			.returning()
			.fetch();
	}

	public List<UUID> ridesWithLapsedHolds(Instant now, int limit) {
		return db.selectDistinct(BOOKINGS.RIDE_ID).from(BOOKINGS).where(lapsed(now)).limit(limit).fetch(BOOKINGS.RIDE_ID);
	}

	/** Skips rows another transaction holds: the next round finds them if they are still there. */
	public List<BookingsRecord> lockLapsed(UUID rideId, Instant now) {
		return db.selectFrom(BOOKINGS)
			.where(BOOKINGS.RIDE_ID.eq(rideId))
			.and(lapsed(now))
			.orderBy(BOOKINGS.ID)
			.forUpdate()
			.skipLocked()
			.fetch();
	}

	/** By ride id; rides without confirmed bookings are left out. */
	public Map<UUID, Confirmed> confirmed(Collection<UUID> rideIds) {
		if (rideIds.isEmpty()) {
			return Map.of();
		}
		return db.select(BOOKINGS.RIDE_ID, DSL.sum(BOOKINGS.SEATS), DSL.sum(BOOKINGS.FARE_TOTAL_MINOR))
			.from(BOOKINGS)
			.where(BOOKINGS.RIDE_ID.in(rideIds))
			.and(BOOKINGS.STATUS.in(BookingStatus.CONFIRMED.name(), BookingStatus.BOARDED.name()))
			.groupBy(BOOKINGS.RIDE_ID)
			.fetchMap(BOOKINGS.RIDE_ID,
					row -> new Confirmed(row.value2().intValueExact(), row.value3().longValueExact()));
	}

	private static Condition lapsed(Instant now) {
		return BOOKINGS.STATUS.eq(BookingStatus.HELD.name())
			.and(BOOKINGS.HOLD_EXPIRES_AT.le(now))
			.or(BOOKINGS.STATUS.eq(BookingStatus.PENDING_DRIVER_APPROVAL.name())
				.and(BOOKINGS.DRIVER_RESPONSE_EXPIRES_AT.le(now)));
	}

	private static List<String> names(Collection<BookingStatus> statuses) {
		return statuses.stream().map(Enum::name).sorted().toList();
	}

	/** A place in a passenger's list. */
	public record Position(Instant pickupAt, UUID id) {
	}

}
