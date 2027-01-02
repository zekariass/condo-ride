package com.condoride.api.booking.application;

import java.time.Duration;
import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

import com.condoride.api.booking.application.BookingEvents.BookingCancelled;
import com.condoride.api.booking.application.BookingEvents.BookingConfirmed;
import com.condoride.api.booking.application.BookingEvents.BookingDriverAccepted;
import com.condoride.api.booking.application.BookingEvents.BookingDriverRejected;
import com.condoride.api.booking.application.BookingEvents.BookingExpired;
import com.condoride.api.booking.application.BookingEvents.BookingPendingDriverApproval;
import com.condoride.api.booking.application.BookingEvents.FareGivenBack;
import com.condoride.api.booking.application.BookingTypes.CancelledBy;
import com.condoride.api.booking.application.BookingTypes.ParticipationType;
import com.condoride.api.booking.application.BookingTypes.PaymentMethod;
import com.condoride.api.booking.infrastructure.BookingStore;
import com.condoride.api.geo.application.PlaceService;
import com.condoride.api.geo.application.PlaceView;
import com.condoride.api.notification.application.Notice.Amount;
import com.condoride.api.notification.application.Notice;
import com.condoride.api.notification.application.Notice.At;
import com.condoride.api.notification.application.Notice.Code;
import com.condoride.api.notification.application.Notice.Count;
import com.condoride.api.notification.application.Notice.Name;
import com.condoride.api.notification.application.Notice.Param;
import com.condoride.api.notification.application.Notice.Target;
import com.condoride.api.notification.application.Notice.TargetKind;
import com.condoride.api.notification.application.NoticeType;
import com.condoride.api.notification.application.Notifier;
import com.condoride.api.payment.application.PaymentCodes.Purpose;
import com.condoride.api.payment.application.PaymentCodes.RefundReason;
import com.condoride.api.payment.application.PaymentEvents.RefundSent;
import com.condoride.api.platform.money.Money;
import com.condoride.api.ride.application.Rides;
import com.condoride.jooq.booking.tables.records.BookingsRecord;

import org.springframework.modulith.events.ApplicationModuleListener;
import org.springframework.stereotype.Component;

/**
 * Who hears of a booking (technical design §16): always the other side, never the one who did it. The exception is the
 * passenger's confirmation, which is what they keep. A passenger is not told why a ride was cancelled, because the
 * reason can be the driver's private matter.
 */
@Component
class BookingNotices {

	/** Reason codes of a ride that did not take place, as opposed to one that was cancelled. */
	private static final Set<String> NOT_OPERATED = Set.of("MINIMUM_NOT_REACHED", "NOT_STARTED");

	/** The pickup of a ride on its way is an estimate. */
	private static final Duration LATE_PICKUP = Duration.ofMinutes(10);

	private final BookingStore bookings;

	private final Rides rides;

	private final PlaceService places;

	private final Notifier notifier;

	BookingNotices(BookingStore bookings, Rides rides, PlaceService places, Notifier notifier) {
		this.bookings = bookings;
		this.rides = rides;
		this.places = places;
		this.notifier = notifier;
	}

	/**
	 * Not for a cash seat on a ride on its way: there {@link BookingDriverAccepted} says it, and the driver has just agreed;
	 * paid online, the driver waits to hear that the money is there. Nor
	 * for a day of a repeating booking: {@link RepeatNotices} tells of many days at once.
	 */
	@ApplicationModuleListener
	void on(BookingConfirmed event) {
		BookingsRecord booking = booking(event.bookingId());
		if (!is(booking, BookingStatus.CONFIRMED)
				|| ParticipationType.EN_ROUTE.name().equals(booking.getParticipationType())
						&& PaymentMethod.CASH.name().equals(booking.getPaymentMethod())
				|| booking.getRecurringSeatBookingId() != null) {
			return;
		}
		confirmed(booking, event.eventId());
	}

	/** Needs a transaction. */
	void confirmed(BookingsRecord booking, UUID eventId) {
		toPassenger(NoticeType.BOOKING_CONFIRMED, booking, eventId, booking.getPickupAt());
		toDriver(NoticeType.SEAT_BOOKED, booking, eventId, booking.getPickupAt());
	}

	/** Also when the ride itself was cancelled: the passenger gets this one message about it. */
	@ApplicationModuleListener
	void on(BookingCancelled event) {
		if (RepeatedDays.RELEASED.equals(event.reasonCode())) {
			return;
		}
		BookingsRecord booking = booking(event.bookingId());
		if (event.cancelledBy() != CancelledBy.PASSENGER) {
			toPassenger(NOT_OPERATED.contains(event.reasonCode()) ? NoticeType.RIDE_NOT_OPERATED
					: NoticeType.RIDE_CANCELLED, booking, event.eventId(), null);
		}
		else if (event.from() == BookingStatus.CONFIRMED) {
			// A request that is withdrawn just disappears from the driver's list.
			toDriver(NoticeType.SEAT_CANCELLED, booking, event.eventId(), booking.getPickupAt().plus(LATE_PICKUP));
		}
	}

	@ApplicationModuleListener
	void on(BookingPendingDriverApproval event) {
		BookingsRecord booking = booking(event.bookingId());
		if (is(booking, BookingStatus.PENDING_DRIVER_APPROVAL)) {
			toDriver(NoticeType.JOIN_REQUESTED, booking, event.eventId(), event.expiresAt());
		}
	}

	@ApplicationModuleListener
	void on(BookingDriverAccepted event) {
		BookingsRecord booking = booking(event.bookingId());
		if (is(booking, BookingStatus.CONFIRMED)) {
			toPassenger(NoticeType.JOIN_ACCEPTED, booking, event.eventId(), booking.getPickupAt().plus(LATE_PICKUP));
		}
		else if (is(booking, BookingStatus.HELD)) {
			toPassenger(NoticeType.JOIN_PAY_NOW, booking, event.eventId(), booking.getHoldExpiresAt());
		}
	}

	@ApplicationModuleListener
	void on(BookingDriverRejected event) {
		toPassenger(NoticeType.JOIN_DECLINED, booking(event.bookingId()), event.eventId(), null);
	}

	@ApplicationModuleListener
	void on(BookingExpired event) {
		if (event.from() == BookingStatus.PENDING_DRIVER_APPROVAL) {
			toPassenger(NoticeType.JOIN_EXPIRED, booking(event.bookingId()), event.eventId(), null);
		}
		else {
			toPassenger(NoticeType.SEAT_NOT_PAID, booking(event.bookingId()), event.eventId(), null);
		}
	}

	/** Not when the passenger cancelled, because the app has just said it. */
	@ApplicationModuleListener
	void on(FareGivenBack event) {
		if (event.reason() == RefundReason.PASSENGER_CANCELLED) {
			return;
		}
		BookingsRecord booking = booking(event.bookingId());
		Map<String, Param> params = params(booking);
		params.put("amount", new Amount(new Money(event.amountMinor(), event.currency())));
		send(NoticeType.MONEY_BACK, booking.getBookerUserId(), params,
				new Target(TargetKind.BOOKING, booking.getId(), Map.of()), event.eventId(), null, event.at());
	}

	/** Also to somebody who cancelled: until now they only knew that it would come. */
	@ApplicationModuleListener
	void on(RefundSent event) {
		if (event.purpose() != Purpose.BOOKING) {
			return;
		}
		BookingsRecord booking = booking(event.subjectId());
		Map<String, Param> params = params(booking);
		params.put("amount", new Amount(new Money(event.amountMinor(), event.currency())));
		send(NoticeType.MONEY_SENT, booking.getBookerUserId(), params,
				new Target(TargetKind.BOOKING, booking.getId(), Map.of()), event.eventId(), null, event.at());
	}

	private void toPassenger(NoticeType type, BookingsRecord booking, UUID eventId, Instant usefulUntil) {
		Map<String, Param> params = params(booking);
		params.put("code", new Code(booking.getCode()));
		send(type, booking.getBookerUserId(), params, new Target(TargetKind.BOOKING, booking.getId(), Map.of()), eventId,
				usefulUntil, booking.getPickupAt());
	}

	private void toDriver(NoticeType type, BookingsRecord booking, UUID eventId, Instant usefulUntil) {
		UUID driverId = rides.find(booking.getRideId()).orElseThrow().driverId();
		send(type, driverId, params(booking), new Target(TargetKind.DRIVER_RIDE, booking.getRideId(), Map.of()), eventId,
				usefulUntil, booking.getPickupAt());
	}

	private void send(NoticeType type, UUID userId, Map<String, Param> params, Target target, UUID eventId,
			Instant usefulUntil, Instant urgentAt) {
		notifier.send(new Notice(type, userId, params, target, eventId + ":" + userId, usefulUntil, urgentAt));
	}

	private Map<String, Param> params(BookingsRecord booking) {
		Map<UUID, PlaceView> byId = places.findAll(Set.of(booking.getPickupPlaceId(), booking.getDropoffPlaceId()));
		Map<String, Param> params = new LinkedHashMap<>();
		params.put("from", name(byId.get(booking.getPickupPlaceId())));
		params.put("to", name(byId.get(booking.getDropoffPlaceId())));
		params.put("at", new At(booking.getPickupAt()));
		params.put("count", new Count(booking.getSeats()));
		return params;
	}

	private BookingsRecord booking(UUID id) {
		return bookings.find(id).orElseThrow();
	}

	private static Name name(PlaceView place) {
		return new Name(place.nameEn(), place.nameAm());
	}

	private static boolean is(BookingsRecord booking, BookingStatus status) {
		return status.name().equals(booking.getStatus());
	}

}
