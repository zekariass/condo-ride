package com.condoride.api.booking.infrastructure;

import java.time.Instant;
import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;

import com.condoride.api.booking.application.BookingStatus;
import com.condoride.api.booking.application.BookingTypes.BoardingMethod;
import com.condoride.api.booking.application.BookingTypes.CancelledBy;
import com.condoride.api.booking.application.BookingTypes.CashCollectionStatus;
import com.condoride.api.booking.application.BookingTypes.ParticipationType;
import com.condoride.api.booking.application.BookingTypes.PaymentStatus;
import com.condoride.api.booking.application.RideBookings.Confirmed;
import com.condoride.api.booking.application.RideBookings.Journey;
import com.condoride.api.booking.application.RideBookings.PastTrip;
import com.condoride.jooq.booking.tables.records.BookingSegmentAllocationsRecord;
import com.condoride.jooq.booking.tables.records.BookingStatusHistoryRecord;
import com.condoride.jooq.booking.tables.records.BookingsRecord;
import org.jooq.Condition;
import org.jooq.DSLContext;
import org.jooq.Field;
import org.jooq.impl.DSL;

import org.springframework.stereotype.Repository;

import static com.condoride.jooq.booking.Tables.BOOKINGS;
import static com.condoride.jooq.booking.Tables.BOOKING_SEGMENT_ALLOCATIONS;
import static com.condoride.jooq.booking.Tables.BOOKING_STATUS_HISTORY;

/** Bookings with their seat allocations and history. */
@Repository
public class BookingStore {

	private static final Condition ACTIVE = BOOKINGS.STATUS.in(names(BookingStatus.ACTIVE));

	/** Written into the statement, so that the partial index is used. */
	private static final Condition CONFIRMED = BOOKINGS.STATUS.eq(DSL.inline(BookingStatus.CONFIRMED.name()));

	private static final Condition COMPLETED = BOOKINGS.STATUS.eq(BookingStatus.COMPLETED.name());

	private static final Condition ASKED_TO_JOIN = BOOKINGS.PARTICIPATION_TYPE.eq(ParticipationType.EN_ROUTE.name());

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

	public List<BookingsRecord> findAll(Collection<UUID> ids) {
		return db.selectFrom(BOOKINGS).where(BOOKINGS.ID.eq(DSL.any(ids.toArray(UUID[]::new)))).fetch();
	}

	public Optional<BookingsRecord> byCode(String code) {
		return db.selectFrom(BOOKINGS).where(BOOKINGS.CODE.eq(code)).fetchOptional();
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

	/** Whether the passenger ever asked to join the ride on its way. */
	public boolean hasAskedToJoin(UUID rideId, UUID passengerId) {
		return db.fetchExists(BOOKINGS,
				BOOKINGS.RIDE_ID.eq(rideId)
					.and(BOOKINGS.BOOKER_USER_ID.eq(passengerId))
					.and(ASKED_TO_JOIN));
	}

	/** Of these rides, the ones the passenger has an active booking on or ever asked to join. */
	public Set<UUID> ridesTaken(Collection<UUID> rideIds, UUID passengerId) {
		return db.selectDistinct(BOOKINGS.RIDE_ID)
			.from(BOOKINGS)
			.where(BOOKINGS.RIDE_ID.in(rideIds))
			.and(BOOKINGS.BOOKER_USER_ID.eq(passengerId))
			.and(ACTIVE.or(ASKED_TO_JOIN))
			.fetchSet(BOOKINGS.RIDE_ID);
	}

	/** Whether the passenger is on a ride at any moment between the two. */
	public boolean hasActiveBetween(UUID passengerId, Instant from, Instant to) {
		return db.fetchExists(BOOKINGS, BOOKINGS.BOOKER_USER_ID.eq(passengerId)
			.and(ACTIVE)
			.and(BOOKINGS.PICKUP_AT.lt(to))
			.and(BOOKINGS.DROPOFF_AT.gt(from)));
	}

	/** Of these rides, the ones each passenger ever booked, by passenger id. */
	public Map<UUID, Set<UUID>> everBooked(Collection<UUID> passengerIds, Collection<UUID> rideIds) {
		return db.selectDistinct(BOOKINGS.BOOKER_USER_ID, BOOKINGS.RIDE_ID)
			.from(BOOKINGS)
			.where(BOOKINGS.BOOKER_USER_ID.in(passengerIds))
			.and(BOOKINGS.RIDE_ID.in(rideIds))
			.fetch()
			.intoGroups(BOOKINGS.BOOKER_USER_ID, BOOKINGS.RIDE_ID)
			.entrySet()
			.stream()
			.collect(Collectors.toMap(Map.Entry::getKey, entry -> Set.copyOf(entry.getValue())));
	}

	/** Active bookings at any moment between the two, by passenger id. */
	public Map<UUID, List<Journey>> journeys(Collection<UUID> passengerIds, Instant from, Instant to) {
		return journeys(passengerIds, ACTIVE, from, to);
	}

	/** Active and completed bookings at any moment between the two, by passenger id. */
	public Map<UUID, List<Journey>> journeysMade(Collection<UUID> passengerIds, Instant from, Instant to) {
		return journeys(passengerIds, ACTIVE.or(COMPLETED), from, to);
	}

	/** Completed bookings, the latest first. */
	public List<PastTrip> pastTrips(UUID passengerId, Instant since, int limit) {
		return db
			.select(BOOKINGS.RIDE_ID, BOOKINGS.PICKUP_PLACE_ID, BOOKINGS.DROPOFF_PLACE_ID, BOOKINGS.PICKUP_AT,
					BOOKINGS.DROPOFF_AT, BOOKINGS.SEATS)
			.from(BOOKINGS)
			.where(BOOKINGS.BOOKER_USER_ID.eq(passengerId))
			.and(COMPLETED)
			.and(BOOKINGS.PICKUP_AT.ge(since))
			.orderBy(BOOKINGS.PICKUP_AT.desc(), BOOKINGS.ID.desc())
			.limit(limit)
			.fetch(row -> new PastTrip(row.value1(), row.value2(), row.value3(), row.value4(), row.value5(),
					row.value6().intValue()));
	}

	private Map<UUID, List<Journey>> journeys(Collection<UUID> passengerIds, Condition statuses, Instant from,
			Instant to) {
		return db.select(BOOKINGS.BOOKER_USER_ID, BOOKINGS.PICKUP_AT, BOOKINGS.DROPOFF_AT)
			.from(BOOKINGS)
			.where(BOOKINGS.BOOKER_USER_ID.in(passengerIds))
			.and(statuses)
			.and(BOOKINGS.PICKUP_AT.lt(to))
			.and(BOOKINGS.DROPOFF_AT.gt(from))
			.fetchGroups(BOOKINGS.BOOKER_USER_ID, row -> new Journey(row.value2(), row.value3()));
	}

	public List<BookingsRecord> activeOn(UUID rideId) {
		return db.selectFrom(BOOKINGS).where(BOOKINGS.RIDE_ID.eq(rideId)).and(ACTIVE).orderBy(BOOKINGS.ID).fetch();
	}

	/** In the order of getting on. */
	public List<BookingsRecord> onRide(UUID rideId, Collection<BookingStatus> statuses) {
		return db.selectFrom(BOOKINGS)
			.where(BOOKINGS.RIDE_ID.eq(rideId))
			.and(BOOKINGS.STATUS.in(names(statuses)))
			.orderBy(BOOKINGS.PICKUP_SEQ, BOOKINGS.DROPOFF_SEQ, BOOKINGS.ID)
			.fetch();
	}

	/** Bookings that get on at {@code stopSeq} or before and are still CONFIRMED. */
	public List<UUID> confirmedUpTo(UUID rideId, int stopSeq) {
		return db.select(BOOKINGS.ID)
			.from(BOOKINGS)
			.where(BOOKINGS.RIDE_ID.eq(rideId))
			.and(BOOKINGS.STATUS.eq(BookingStatus.CONFIRMED.name()))
			.and(BOOKINGS.PICKUP_SEQ.le((short) stopSeq))
			.orderBy(BOOKINGS.PICKUP_SEQ, BOOKINGS.ID)
			.fetch(BOOKINGS.ID);
	}

	/**
	 * Upcoming: active, also when the ride runs late; soonest first. Past: everything else, newest first.
	 *
	 * @param after the last row of the previous page, or {@code null}
	 */
	public List<BookingsRecord> page(UUID passengerId, boolean upcoming, Position after, int limit) {
		Condition condition = BOOKINGS.BOOKER_USER_ID.eq(passengerId).and(upcoming ? ACTIVE : DSL.not(ACTIVE));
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

	/** @return {@code false} when the booking is not in {@code from} any more; nothing changed then. So do the others. */
	public boolean move(UUID id, BookingStatus from, BookingStatus to) {
		return move(id, from, to, Map.of());
	}

	public boolean accept(UUID id, Instant now) {
		return move(id, BookingStatus.PENDING_DRIVER_APPROVAL, BookingStatus.CONFIRMED,
				Map.of(BOOKINGS.CONFIRMED_AT, now));
	}

	/** The driver accepted, and the passenger has to pay online until then. */
	public boolean acceptUntilPaid(UUID id, Instant payUntil) {
		return move(id, BookingStatus.PENDING_DRIVER_APPROVAL, BookingStatus.HELD,
				Map.of(BOOKINGS.HOLD_EXPIRES_AT, payUntil));
	}

	/** Nobody paid in time. It can still become paid: see below. */
	public boolean expireUnpaid(UUID id) {
		return move(id, BookingStatus.HELD, BookingStatus.EXPIRED,
				Map.of(BOOKINGS.PAYMENT_STATUS, PaymentStatus.FAILED.name()));
	}

	/** @param from HELD, or EXPIRED when the money came late and the seats were taken again */
	public boolean paid(UUID id, BookingStatus from, UUID paymentId, Instant now) {
		return move(id, from, BookingStatus.CONFIRMED, Map.of(BOOKINGS.CONFIRMED_AT, now, BOOKINGS.PAYMENT_STATUS,
				PaymentStatus.PAID.name(), BOOKINGS.PAYMENT_ID, paymentId));
	}

	/** So much more of what was paid goes back. */
	public void refunded(UUID id, long amountMinor) {
		Field<Long> sum = BOOKINGS.REFUNDED_MINOR.plus(amountMinor);
		db.update(BOOKINGS)
			.set(BOOKINGS.REFUNDED_MINOR, sum)
			.set(BOOKINGS.PAYMENT_STATUS,
					DSL.when(sum.eq(BOOKINGS.PASSENGER_PAYABLE_MINOR), PaymentStatus.REFUNDED.name())
						.otherwise(PaymentStatus.PARTIALLY_REFUNDED.name()))
			.set(BOOKINGS.VERSION, BOOKINGS.VERSION.plus(1))
			.where(BOOKINGS.ID.eq(id))
			.execute();
	}

	/** Cancelled bookings of which a part was kept. */
	public List<BookingsRecord> cancelledWithFee(UUID rideId) {
		return db.selectFrom(BOOKINGS)
			.where(BOOKINGS.RIDE_ID.eq(rideId))
			.and(BOOKINGS.STATUS.eq(BookingStatus.CANCELLED.name()))
			.and(BOOKINGS.PAYMENT_STATUS.in(PaymentStatus.PAID.name(), PaymentStatus.PARTIALLY_REFUNDED.name()))
			.orderBy(BOOKINGS.ID)
			.fetch();
	}

	public boolean board(UUID id, BoardingMethod method, boolean offline, Instant at) {
		return move(id, BookingStatus.CONFIRMED, BookingStatus.BOARDED, Map.of(BOOKINGS.BOARDED_AT, at,
				BOOKINGS.BOARDING_METHOD, method.name(), BOOKINGS.BOARDING_OFFLINE, offline));
	}

	public boolean dropOff(UUID id, Instant at) {
		return move(id, BookingStatus.BOARDED, BookingStatus.COMPLETED, Map.of(BOOKINGS.DROPPED_OFF_AT, at));
	}

	private boolean move(UUID id, BookingStatus from, BookingStatus to, Map<? extends Field<?>, ?> more) {
		return db.update(BOOKINGS)
			.set(BOOKINGS.STATUS, to.name())
			.set(BOOKINGS.VERSION, BOOKINGS.VERSION.plus(1))
			.set(more)
			.where(BOOKINGS.ID.eq(id))
			.and(BOOKINGS.STATUS.eq(from.name()))
			.execute() == 1;
	}

	/** Records or corrects whether the cash was paid. @return {@code false} when it is not {@code from} any more */
	public boolean recordCash(UUID id, CashCollectionStatus from, CashCollectionStatus to, Instant at) {
		return db.update(BOOKINGS)
			.set(BOOKINGS.CASH_COLLECTION_STATUS, to.name())
			.set(BOOKINGS.CASH_RECORDED_AT, at)
			.set(BOOKINGS.VERSION, BOOKINGS.VERSION.plus(1))
			.where(BOOKINGS.ID.eq(id))
			.and(BOOKINGS.CASH_COLLECTION_STATUS.eq(from.name()))
			.and(BOOKINGS.STATUS.in(BookingStatus.BOARDED.name(), BookingStatus.COMPLETED.name()))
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

	/** Takes back what was released. The caller has reserved the seats on the ride. */
	public void retakeAllocations(UUID bookingId) {
		db.update(BOOKING_SEGMENT_ALLOCATIONS)
			.set(BOOKING_SEGMENT_ALLOCATIONS.STATUS, "ACTIVE")
			.setNull(BOOKING_SEGMENT_ALLOCATIONS.RELEASED_AT)
			.where(BOOKING_SEGMENT_ALLOCATIONS.BOOKING_ID.eq(bookingId))
			.execute();
	}

	/** @param status HELD or PENDING_DRIVER_APPROVAL */
	public List<UUID> ridesWithLapsed(BookingStatus status, Instant now, int limit) {
		return db.selectDistinct(BOOKINGS.RIDE_ID)
			.from(BOOKINGS)
			.where(lapsed(status, now))
			.limit(limit)
			.fetch(BOOKINGS.RIDE_ID);
	}

	/** Bookings of any ride whose time to be paid ended before the one, or whose time to be answered before the other. */
	public int countLapsed(Instant heldUntil, Instant pendingUntil) {
		return db.fetchCount(BOOKINGS, lapsed(BookingStatus.HELD, heldUntil)
			.or(lapsed(BookingStatus.PENDING_DRIVER_APPROVAL, pendingUntil)));
	}

	/** Skips rows another transaction holds: the next round finds them if they are still there. */
	public List<BookingsRecord> lockLapsed(UUID rideId, BookingStatus status, Instant now) {
		return db.selectFrom(BOOKINGS)
			.where(BOOKINGS.RIDE_ID.eq(rideId))
			.and(lapsed(status, now))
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

	/** Santim by ride id, of bookings whose cash was collected; rides without any are left out. */
	public Map<UUID, Long> collectedCommission(Collection<UUID> rideIds) {
		if (rideIds.isEmpty()) {
			return Map.of();
		}
		return db.select(BOOKINGS.RIDE_ID, DSL.sum(BOOKINGS.COMMISSION_MINOR))
			.from(BOOKINGS)
			.where(BOOKINGS.RIDE_ID.in(rideIds))
			.and(BOOKINGS.STATUS.eq(BookingStatus.COMPLETED.name()))
			.and(BOOKINGS.CASH_COLLECTION_STATUS.eq(CashCollectionStatus.COLLECTED.name()))
			.and(BOOKINGS.COMMISSION_MINOR.gt(0L))
			.groupBy(BOOKINGS.RIDE_ID)
			.fetchMap(BOOKINGS.RIDE_ID, row -> row.value2().longValueExact());
	}

	/** The rides on which this passenger was carried; of those paid for only, if asked. */
	public List<UUID> ridesMade(UUID passengerId, boolean paidOnly) {
		return db.selectDistinct(BOOKINGS.RIDE_ID)
			.from(BOOKINGS)
			.where(BOOKINGS.BOOKER_USER_ID.eq(passengerId))
			.and(COMPLETED)
			.and(paidOnly ? BOOKINGS.CASH_COLLECTION_STATUS.eq(CashCollectionStatus.COLLECTED.name())
				.or(BOOKINGS.PAYMENT_STATUS.eq(PaymentStatus.PAID.name())) : DSL.noCondition())
			.fetch(BOOKINGS.RIDE_ID);
	}

	// ------------------------------------------------------------------------------------------------ reminders

	/** The active one before any other, then the newest. */
	public Optional<BookingsRecord> latestConfirmed(UUID passengerId, UUID rideId) {
		return db.selectFrom(BOOKINGS)
			.where(BOOKINGS.RIDE_ID.eq(rideId))
			.and(BOOKINGS.BOOKER_USER_ID.eq(passengerId))
			.and(BOOKINGS.CONFIRMED_AT.isNotNull())
			.orderBy(DSL.field(ACTIVE).desc(), BOOKINGS.CREATED_AT.desc(), BOOKINGS.ID.desc())
			.limit(1)
			.fetchOptional();
	}

	/** How many the driver of this ride collects at their block. */
	public int blockPickups(UUID rideId) {
		return db.fetchCount(BOOKINGS, BOOKINGS.RIDE_ID.eq(rideId).and(ACTIVE).and(BOOKINGS.BLOCK_LABEL.isNotNull()));
	}

	/** The booking the passenger made last to walk to a stop, whatever became of it. */
	public Optional<BookingsRecord> newest(UUID passengerId) {
		return db.selectFrom(BOOKINGS)
			.where(BOOKINGS.BOOKER_USER_ID.eq(passengerId))
			.and(BOOKINGS.PICKUP_SURCHARGE_MINOR.eq(0L))
			.orderBy(BOOKINGS.CREATED_AT.desc(), BOOKINGS.ID.desc())
			.limit(1)
			.fetchOptional();
	}

	/**
	 * The reminder to leave is open again.
	 *
	 * @param walkMinutes {@code null} for no reminder
	 * @return {@code false} when the booking is not CONFIRMED; nothing changed then
	 */
	public boolean setWalkMinutes(UUID id, Integer walkMinutes) {
		return setWalkMinutes(BOOKINGS.ID.eq(id), walkMinutes) == 1;
	}

	/** The same for the later days of the repeating booking that made this one. */
	public void setWalkMinutesAfter(BookingsRecord day, Integer walkMinutes) {
		setWalkMinutes(BOOKINGS.RECURRING_SEAT_BOOKING_ID.eq(day.getRecurringSeatBookingId())
			.and(BOOKINGS.PICKUP_AT.gt(day.getPickupAt())), walkMinutes);
	}

	private int setWalkMinutes(Condition which, Integer walkMinutes) {
		return db.update(BOOKINGS)
			.set(BOOKINGS.WALK_MINUTES, walkMinutes == null ? null : walkMinutes.shortValue())
			.setNull(BOOKINGS.LEAVE_REMINDED_AT)
			.set(BOOKINGS.VERSION, BOOKINGS.VERSION.plus(1))
			.where(which)
			.and(CONFIRMED)
			.execute();
	}

	/** The last day this repeating booking has booked and that was not cancelled. */
	public Optional<BookingsRecord> lastDay(UUID repeatId) {
		return db.selectFrom(BOOKINGS)
			.where(BOOKINGS.RECURRING_SEAT_BOOKING_ID.eq(repeatId))
			.and(BOOKINGS.CANCELLED_AT.isNull())
			.orderBy(BOOKINGS.PICKUP_AT.desc())
			.limit(1)
			.fetchOptional();
	}

	/**
	 * Who boards until then, by the plan, and has a reminder to leave that is not decided yet; soonest first.
	 *
	 * @param after the last row of the previous page, or {@code null}
	 */
	public List<BookingsRecord> withoutLeaveReminder(Instant until, Position after, int limit) {
		return db.selectFrom(BOOKINGS)
			.where(CONFIRMED)
			.and(BOOKINGS.PICKUP_AT.le(until))
			.and(BOOKINGS.WALK_MINUTES.isNotNull())
			.and(BOOKINGS.LEAVE_REMINDED_AT.isNull())
			.and(after == null ? DSL.noCondition()
					: DSL.row(BOOKINGS.PICKUP_AT, BOOKINGS.ID).gt(after.pickupAt(), after.id()))
			.orderBy(BOOKINGS.PICKUP_AT, BOOKINGS.ID)
			.limit(limit)
			.fetch();
	}

	/** @return {@code false} when it was decided already, or the booking is not as it was read; nothing changed then */
	public boolean leaveReminded(UUID id, short walkMinutes, Instant now) {
		return db.update(BOOKINGS)
			.set(BOOKINGS.LEAVE_REMINDED_AT, now)
			.where(BOOKINGS.ID.eq(id))
			.and(CONFIRMED)
			.and(BOOKINGS.WALK_MINUTES.eq(walkMinutes))
			.and(BOOKINGS.LEAVE_REMINDED_AT.isNull())
			.execute() == 1;
	}

	/** Who boards until then and has not heard that the vehicle comes, soonest first. */
	public List<BookingsRecord> withoutArrivalNotice(Instant until, Position after, int limit) {
		return db.selectFrom(BOOKINGS)
			.where(CONFIRMED)
			.and(BOOKINGS.PICKUP_AT.le(until))
			.and(BOOKINGS.ARRIVAL_TOLD_AT.isNull())
			.and(after == null ? DSL.noCondition()
					: DSL.row(BOOKINGS.PICKUP_AT, BOOKINGS.ID).gt(after.pickupAt(), after.id()))
			.orderBy(BOOKINGS.PICKUP_AT, BOOKINGS.ID)
			.limit(limit)
			.fetch();
	}

	/** @return {@code false} when it was decided already or the passenger is not waiting any more */
	public boolean arrivalTold(UUID id, Instant now) {
		return db.update(BOOKINGS)
			.set(BOOKINGS.ARRIVAL_TOLD_AT, now)
			.where(BOOKINGS.ID.eq(id))
			.and(CONFIRMED)
			.and(BOOKINGS.ARRIVAL_TOLD_AT.isNull())
			.execute() == 1;
	}

	/** Passengers who board between the two, in the order of their ids. @param after the last of the previous page */
	public List<UUID> passengersBetween(Instant from, Instant to, UUID after, int limit) {
		return db.selectDistinct(BOOKINGS.BOOKER_USER_ID)
			.from(BOOKINGS)
			.where(CONFIRMED)
			.and(BOOKINGS.PICKUP_AT.ge(from))
			.and(BOOKINGS.PICKUP_AT.lt(to))
			.and(after == null ? DSL.noCondition() : BOOKINGS.BOOKER_USER_ID.gt(after))
			.orderBy(BOOKINGS.BOOKER_USER_ID)
			.limit(limit)
			.fetch(BOOKINGS.BOOKER_USER_ID);
	}

	/** Soonest first. */
	public List<BookingsRecord> confirmedBetween(UUID passengerId, Instant from, Instant to) {
		return db.selectFrom(BOOKINGS)
			.where(CONFIRMED)
			.and(BOOKINGS.BOOKER_USER_ID.eq(passengerId))
			.and(BOOKINGS.PICKUP_AT.ge(from))
			.and(BOOKINGS.PICKUP_AT.lt(to))
			.orderBy(BOOKINGS.PICKUP_AT, BOOKINGS.ID)
			.fetch();
	}

	private static Condition lapsed(BookingStatus status, Instant now) {
		return BOOKINGS.STATUS.eq(DSL.inline(status.name()))
			.and(switch (status) {
				case HELD -> BOOKINGS.HOLD_EXPIRES_AT.le(now);
				case PENDING_DRIVER_APPROVAL -> BOOKINGS.DRIVER_RESPONSE_EXPIRES_AT.le(now);
				default -> throw new IllegalArgumentException(status + " has no deadline");
			});
	}

	private static List<String> names(Collection<BookingStatus> statuses) {
		return statuses.stream().map(Enum::name).sorted().toList();
	}

	/** A place in a passenger's list. */
	public record Position(Instant pickupAt, UUID id) {
	}

}
