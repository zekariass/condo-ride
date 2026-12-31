package com.condoride.api.booking.application;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

import com.condoride.api.booking.application.BookingEvents.BookingCancelled;
import com.condoride.api.booking.application.BookingEvents.BookingConfirmed;
import com.condoride.api.booking.application.BookingEvents.BookingDriverAccepted;
import com.condoride.api.booking.application.BookingEvents.BookingDriverRejected;
import com.condoride.api.booking.application.BookingEvents.BookingExpired;
import com.condoride.api.booking.application.BookingEvents.BookingPendingDriverApproval;
import com.condoride.api.booking.application.BookingEvents.CashCollectionRecorded;
import com.condoride.api.booking.application.BookingEvents.PassengerBoarded;
import com.condoride.api.booking.application.BookingEvents.PassengerDroppedOff;
import com.condoride.api.booking.application.BookingEvents.PassengerNoShow;
import com.condoride.api.booking.application.BookingTypes.BoardingMethod;
import com.condoride.api.booking.application.BookingTypes.CancelledBy;
import com.condoride.api.booking.application.BookingTypes.CashCollectionStatus;
import com.condoride.api.booking.infrastructure.BookingStore;
import com.condoride.api.platform.id.Ids;
import com.condoride.api.platform.metrics.Tally;
import com.condoride.api.platform.realtime.Realtime;
import com.condoride.api.platform.realtime.Realtime.UserQueue;
import com.condoride.api.platform.web.CorrelationId;
import com.condoride.api.ride.application.Rides;
import com.condoride.jooq.booking.tables.records.BookingSegmentAllocationsRecord;
import com.condoride.jooq.booking.tables.records.BookingStatusHistoryRecord;
import com.condoride.jooq.booking.tables.records.BookingsRecord;

import org.springframework.context.ApplicationEventPublisher;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

/**
 * Status changes of bookings (technical design §8.2, §10.2): each one writes the booking, its seats, a history row and
 * an outbox event in the same transaction, and tells the phones concerned once it has committed.
 *
 * <p>The caller has locked the ride, always before any booking row. So the changes of all bookings of a ride, and the
 * ride's own cancellation, happen one after the other and in the same lock order.
 */
@Component
class BookingTransitions {

	private static final String BOOKINGS_TALLY = "condoride.bookings";

	private final BookingStore bookings;

	private final Rides rides;

	private final ApplicationEventPublisher events;

	private final Realtime realtime;

	private final Tally tally;

	BookingTransitions(BookingStore bookings, Rides rides, ApplicationEventPublisher events, Realtime realtime, Tally tally) {
		this.bookings = bookings;
		this.rides = rides;
		this.events = events;
		this.realtime = realtime;
		this.tally = tally;
		startAtZero("NONE", BookingStatus.CONFIRMED, BookingStatus.PENDING_DRIVER_APPROVAL);
		startAtZero(BookingStatus.PENDING_DRIVER_APPROVAL.name(), BookingStatus.CONFIRMED, BookingStatus.REJECTED,
				BookingStatus.EXPIRED, BookingStatus.CANCELLED);
		startAtZero(BookingStatus.CONFIRMED.name(), BookingStatus.CANCELLED, BookingStatus.NO_SHOW, BookingStatus.BOARDED);
		startAtZero(BookingStatus.BOARDED.name(), BookingStatus.COMPLETED);
	}

	private void startAtZero(String from, BookingStatus... to) {
		for (BookingStatus status : to) {
			tally.startAtZero(BOOKINGS_TALLY, "from", from, "to", status.name());
		}
	}

	/** @param booking just inserted as CONFIRMED, with its seats */
	@Transactional(propagation = Propagation.MANDATORY)
	void confirmed(BookingsRecord booking, Instant now) {
		record(booking, null, BookingStatus.CONFIRMED, null, CancelledBy.PASSENGER, booking.getBookerUserId(), now);
		events.publishEvent(new BookingConfirmed(Ids.newId(), booking.getId(), booking.getRideId(),
				booking.getBookerUserId(), booking.getSeats(), now));
	}

	/**
	 * @param booking as read under the ride's lock
	 * @param reason what the passenger sees, or {@code null}
	 * @param reasonCode for the event, and for the history unless the passenger cancels
	 * @return {@code false} when the booking had already left that status; nothing is released then
	 */
	@Transactional(propagation = Propagation.MANDATORY)
	boolean cancel(BookingsRecord booking, CancelledBy by, UUID actorId, String reason, String reasonCode,
			Instant now) {
		BookingStatus from = BookingStatus.valueOf(booking.getStatus());
		if (!BookingStatus.ACTIVE.contains(from) || !bookings.cancel(booking.getId(), from, by, reason, now)) {
			return false;
		}
		releaseSeats(booking, now);
		record(booking, from, BookingStatus.CANCELLED, by == CancelledBy.PASSENGER ? reason : reasonCode, by, actorId,
				now);
		events.publishEvent(new BookingCancelled(Ids.newId(), booking.getId(), booking.getRideId(),
				booking.getBookerUserId(), from, by, reasonCode, now));
		return true;
	}

	/** @param booking just inserted as PENDING_DRIVER_APPROVAL, with its seats */
	@Transactional(propagation = Propagation.MANDATORY)
	void requested(BookingsRecord booking, UUID driverId, Instant now) {
		record(booking, null, BookingStatus.PENDING_DRIVER_APPROVAL, null, CancelledBy.PASSENGER,
				booking.getBookerUserId(), now);
		events.publishEvent(new BookingPendingDriverApproval(Ids.newId(), booking.getId(), booking.getRideId(),
				booking.getBookerUserId(), driverId, booking.getSeats(), booking.getDriverResponseExpiresAt(), now));
	}

	/** A cash request the driver takes: the seats it holds are now booked. */
	@Transactional(propagation = Propagation.MANDATORY)
	boolean accept(BookingsRecord booking, UUID driverId, Instant now) {
		if (!bookings.accept(booking.getId(), now)) {
			return false;
		}
		record(booking, BookingStatus.PENDING_DRIVER_APPROVAL, BookingStatus.CONFIRMED, null, CancelledBy.DRIVER,
				driverId, now);
		events.publishEvent(new BookingDriverAccepted(Ids.newId(), booking.getId(), booking.getRideId(),
				booking.getBookerUserId(), driverId, now));
		events.publishEvent(new BookingConfirmed(Ids.newId(), booking.getId(), booking.getRideId(),
				booking.getBookerUserId(), booking.getSeats(), now));
		return true;
	}

	/** @param reason the driver's words, for the history only, or {@code null} */
	@Transactional(propagation = Propagation.MANDATORY)
	boolean reject(BookingsRecord booking, UUID driverId, String reason, Instant now) {
		if (!bookings.move(booking.getId(), BookingStatus.PENDING_DRIVER_APPROVAL, BookingStatus.REJECTED)) {
			return false;
		}
		releaseSeats(booking, now);
		record(booking, BookingStatus.PENDING_DRIVER_APPROVAL, BookingStatus.REJECTED, reason, CancelledBy.DRIVER,
				driverId, now);
		events.publishEvent(new BookingDriverRejected(Ids.newId(), booking.getId(), booking.getRideId(),
				booking.getBookerUserId(), driverId, now));
		return true;
	}

	/** @param at by the driver's phone, as in the methods below */
	@Transactional(propagation = Propagation.MANDATORY)
	boolean board(BookingsRecord booking, UUID driverId, BoardingMethod method, boolean offline, Instant at,
			Instant now) {
		if (!bookings.board(booking.getId(), method, offline, at)) {
			return false;
		}
		recordByDriver(booking, BookingStatus.CONFIRMED, BookingStatus.BOARDED, method.name(), driverId, at, now);
		events.publishEvent(new PassengerBoarded(Ids.newId(), booking.getId(), booking.getRideId(),
				booking.getBookerUserId(), booking.getSeats(), method, offline, at, now));
		return true;
	}

	/** The seats are free for others from here on. @param flag why somebody should look at it, or {@code null} */
	@Transactional(propagation = Propagation.MANDATORY)
	boolean noShow(BookingsRecord booking, UUID driverId, String flag, Instant at, Instant now) {
		if (!bookings.move(booking.getId(), BookingStatus.CONFIRMED, BookingStatus.NO_SHOW)) {
			return false;
		}
		releaseSeats(booking, now);
		recordByDriver(booking, BookingStatus.CONFIRMED, BookingStatus.NO_SHOW, flag, driverId, at, now);
		events.publishEvent(new PassengerNoShow(Ids.newId(), booking.getId(), booking.getRideId(),
				booking.getBookerUserId(), booking.getSeats(), flag != null, at, now));
		return true;
	}

	/** Releases no seats: nobody books a section that has been driven, and a past ride keeps its counts (§10.3). */
	@Transactional(propagation = Propagation.MANDATORY)
	boolean dropOff(BookingsRecord booking, UUID driverId, String reason, Instant at, Instant now) {
		if (!bookings.dropOff(booking.getId(), at)) {
			return false;
		}
		recordByDriver(booking, BookingStatus.BOARDED, BookingStatus.COMPLETED, reason, driverId, at, now);
		events.publishEvent(new PassengerDroppedOff(Ids.newId(), booking.getId(), booking.getRideId(),
				booking.getBookerUserId(), booking.getSeats(), at, now));
		return true;
	}

	/** Not a change of status, so without a history row: the driver's event and the outbox keep it. */
	@Transactional(propagation = Propagation.MANDATORY)
	boolean cash(BookingsRecord booking, UUID driverId, CashCollectionStatus to, Instant at, Instant now) {
		CashCollectionStatus from = CashCollectionStatus.valueOf(booking.getCashCollectionStatus());
		if (!bookings.recordCash(booking.getId(), from, to, at)) {
			return false;
		}
		events.publishEvent(new CashCollectionRecorded(Ids.newId(), booking.getId(), booking.getRideId(),
				booking.getBookerUserId(), driverId, to, booking.getPassengerPayableMinor(), booking.getCurrency(), at,
				now));
		return true;
	}

	/**
	 * @param booking HELD or PENDING_DRIVER_APPROVAL
	 * @param reasonCode for the history: why it was not confirmed in time
	 */
	@Transactional(propagation = Propagation.MANDATORY)
	boolean expire(BookingsRecord booking, String reasonCode, Instant now) {
		BookingStatus from = BookingStatus.valueOf(booking.getStatus());
		if (!bookings.move(booking.getId(), from, BookingStatus.EXPIRED)) {
			return false;
		}
		releaseSeats(booking, now);
		record(booking, from, BookingStatus.EXPIRED, reasonCode, CancelledBy.SYSTEM, null, now);
		events.publishEvent(new BookingExpired(Ids.newId(), booking.getId(), booking.getRideId(),
				booking.getBookerUserId(), from, now));
		return true;
	}

	/** The allocation rows say what to give back; they can be released only once. */
	private void releaseSeats(BookingsRecord booking, Instant now) {
		List<BookingSegmentAllocationsRecord> released = bookings.releaseAllocations(booking.getId(), now);
		if (released.size() != booking.getDropoffSeq() - booking.getPickupSeq()) {
			throw new IllegalStateException("booking " + booking.getId() + " does not hold the seats of its section");
		}
		rides.release(booking.getRideId(), booking.getPickupSeq(), booking.getDropoffSeq(), booking.getSeats());
	}

	private void recordByDriver(BookingsRecord booking, BookingStatus from, BookingStatus to, String reason,
			UUID driverId, Instant at, Instant now) {
		record(booking, from, to, reason, CancelledBy.DRIVER, driverId, at, now);
	}

	private void record(BookingsRecord booking, BookingStatus from, BookingStatus to, String reason, CancelledBy actor,
			UUID actorId, Instant now) {
		record(booking, from, to, reason, actor, actorId, null, now);
	}

	private void record(BookingsRecord booking, BookingStatus from, BookingStatus to, String reason, CancelledBy actor,
			UUID actorId, Instant deviceRecordedAt, Instant now) {
		bookings.insertHistory(new BookingStatusHistoryRecord().setId(Ids.newId())
			.setBookingId(booking.getId())
			.setFromStatus(from == null ? null : from.name())
			.setToStatus(to.name())
			.setReason(reason)
			.setActorType(actor.name())
			.setActorId(actorId)
			.setDeviceRecordedAt(deviceRecordedAt)
			.setCorrelationId(CorrelationId.current())
			.setAt(now));
		tally.count(BOOKINGS_TALLY, "from", from == null ? "NONE" : from.name(), "to", to.name());
		realtime.toUser(booking.getBookerUserId(), UserQueue.BOOKINGS,
				new BookingChanged(booking.getId(), booking.getRideId(), to, now));
		if (from == BookingStatus.PENDING_DRIVER_APPROVAL || to == BookingStatus.PENDING_DRIVER_APPROVAL) {
			// Also when a request goes away: the driver's list has changed either way.
			rides.find(booking.getRideId())
				.ifPresent(ride -> realtime.toUser(ride.driverId(), UserQueue.EN_ROUTE_REQUESTS,
						new JoinRequestsChanged(booking.getId(), booking.getRideId(), now)));
		}
	}

	/** {@code /user/queue/bookings} */
	record BookingChanged(UUID bookingId, UUID rideId, BookingStatus status, Instant at) {
	}

	/** {@code /user/queue/en-route-requests} */
	record JoinRequestsChanged(UUID bookingId, UUID rideId, Instant at) {
	}

}
