package com.condoride.api.booking.application;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

import com.condoride.api.booking.application.BookingEvents.BookingCancelled;
import com.condoride.api.booking.application.BookingEvents.BookingConfirmed;
import com.condoride.api.booking.application.BookingEvents.BookingExpired;
import com.condoride.api.booking.application.BookingTypes.CancelledBy;
import com.condoride.api.booking.infrastructure.BookingStore;
import com.condoride.api.platform.id.Ids;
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
 * an outbox event in the same transaction.
 *
 * <p>The caller has locked the ride, always before any booking row. So the changes of all bookings of a ride, and the
 * ride's own cancellation, happen one after the other and in the same lock order.
 */
@Component
class BookingTransitions {

	private final BookingStore bookings;

	private final Rides rides;

	private final ApplicationEventPublisher events;

	BookingTransitions(BookingStore bookings, Rides rides, ApplicationEventPublisher events) {
		this.bookings = bookings;
		this.rides = rides;
		this.events = events;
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

	/** @param booking HELD or PENDING_DRIVER_APPROVAL, past its deadline */
	@Transactional(propagation = Propagation.MANDATORY)
	boolean expire(BookingsRecord booking, Instant now) {
		BookingStatus from = BookingStatus.valueOf(booking.getStatus());
		if (!bookings.expire(booking.getId(), from)) {
			return false;
		}
		releaseSeats(booking, now);
		record(booking, from, BookingStatus.EXPIRED,
				from == BookingStatus.HELD ? "HOLD_EXPIRED" : "DRIVER_RESPONSE_EXPIRED", CancelledBy.SYSTEM, null, now);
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

	private void record(BookingsRecord booking, BookingStatus from, BookingStatus to, String reason, CancelledBy actor,
			UUID actorId, Instant now) {
		bookings.insertHistory(new BookingStatusHistoryRecord().setId(Ids.newId())
			.setBookingId(booking.getId())
			.setFromStatus(from == null ? null : from.name())
			.setToStatus(to.name())
			.setReason(reason)
			.setActorType(actor.name())
			.setActorId(actorId)
			.setCorrelationId(CorrelationId.current())
			.setAt(now));
	}

}
