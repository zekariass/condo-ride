package com.condoride.api.booking.application;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.time.Clock;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;
import java.util.stream.Stream;

import com.condoride.api.booking.application.BookingTypes.BoardingMethod;
import com.condoride.api.booking.application.BookingTypes.CashCollectionStatus;
import com.condoride.api.booking.application.DriverRunCommands.RideEvent;
import com.condoride.api.booking.application.DriverRunCommands.RideEventType;
import com.condoride.api.booking.application.DriverRunViews.EventOutcome;
import com.condoride.api.booking.application.DriverRunViews.EventResult;
import com.condoride.api.booking.application.DriverRunViews.EventResults;
import com.condoride.api.booking.application.DriverRunViews.RejectionCode;
import com.condoride.api.booking.infrastructure.BookingStore;
import com.condoride.api.booking.infrastructure.DriverEventStore;
import com.condoride.api.geo.application.LatLng;
import com.condoride.api.geo.application.PlaceService;
import com.condoride.api.platform.crypto.FieldCipher;
import com.condoride.api.platform.web.problem.ApiException;
import com.condoride.api.platform.web.problem.ErrorCode;
import com.condoride.api.ride.application.RideRuns;
import com.condoride.api.ride.application.RideRuns.Progress;
import com.condoride.api.ride.application.RideRuns.StopProgress;
import com.condoride.api.ride.application.RideStatus;
import com.condoride.api.ride.application.Rides;
import com.condoride.api.ride.application.Rides.Ride;
import com.condoride.api.ride.application.Rides.Stop;
import com.condoride.jooq.booking.tables.records.BookingsRecord;
import com.condoride.jooq.booking.tables.records.DriverRideEventsRecord;

import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * What the driver records on the way: stops, boarding, no-shows, cash and drop-offs, at once or later from the phone's
 * offline queue (API specification §3.7).
 *
 * <p>Each event has its own transaction, so one that is refused does not take the others with it. The event's id is
 * stored in the same transaction as its effect: sending a batch again, or half of it after a lost answer, changes
 * nothing and gets the same answers. An unexpected failure fails the whole call; the phone sends the batch again and
 * what was applied before is recognised.
 *
 * <p>The PIN or QR payload is compared and forgotten. It is not part of the stored hash either.
 */
@Service
public class DriverRideEvents {

	private static final String HASH_PURPOSE = "booking.driver-ride-event";

	private static final double METRES_PER_DEGREE = 111_195;

	private final Rides rides;

	private final RideRuns runs;

	private final BookingStore bookings;

	private final DriverEventStore events;

	private final BookingTransitions transitions;

	private final BoardingCodes codes;

	private final PlaceService places;

	private final FieldCipher cipher;

	private final RunProperties run;

	private final TransactionTemplate tx;

	private final Clock clock;

	DriverRideEvents(Rides rides, RideRuns runs, BookingStore bookings, DriverEventStore events,
			BookingTransitions transitions, BoardingCodes codes, PlaceService places, FieldCipher cipher,
			RunProperties run, TransactionTemplate tx, Clock clock) {
		this.rides = rides;
		this.runs = runs;
		this.bookings = bookings;
		this.events = events;
		this.transitions = transitions;
		this.codes = codes;
		this.places = places;
		this.cipher = cipher;
		this.run = run;
		this.tx = tx;
		this.clock = clock;
	}

	/** In the given order, which is the order in which things happened. */
	public EventResults apply(UUID driverId, UUID rideId, List<RideEvent> batch) {
		DriversRide.of(rides.find(rideId), driverId);
		return new EventResults(batch.stream().map(event -> apply(driverId, rideId, event)).toList());
	}

	private EventResult apply(UUID driverId, UUID rideId, RideEvent event) {
		// Before the ride is locked, because it can ask Redis and the routing provider and records passed stops under the
		// same lock. For each no-show anew: an arrival earlier in the batch starts the waiting time.
		Progress progress = event.type() == RideEventType.NO_SHOW ? runs.progress(Set.of(rideId)).get(rideId) : null;
		try {
			return tx.execute(status -> once(driverId, rideId, event, null, progress));
		}
		catch (ApiException refused) {
			// The ride module refused, which rolled everything back; the refusal is remembered like any other.
			RejectionCode code = refused.code() == ErrorCode.NOT_FOUND ? RejectionCode.NOT_FOUND
					: RejectionCode.INVALID_STATE;
			return tx.execute(status -> once(driverId, rideId, event, Answer.no(code), progress));
		}
	}

	/** @param given the answer if it is already known, else {@code null} */
	private EventResult once(UUID driverId, UUID rideId, RideEvent event, Answer given, Progress progress) {
		Ride ride = rides.lock(rideId).orElseThrow();
		Instant now = clock.instant().truncatedTo(ChronoUnit.MICROS);
		boolean plausible = run.plausible(event.deviceRecordedAt(), ride.departureAt(), now);
		BookingsRecord booking = event.bookingId() == null ? null
				: bookings.find(event.bookingId()).filter(found -> found.getRideId().equals(rideId)).orElse(null);
		String hash = hash(driverId, rideId, event);
		boolean isNew = events.claim(new DriverRideEventsRecord().setEventId(event.eventId())
			.setRideId(rideId)
			.setDriverId(driverId)
			.setBookingId(booking == null ? null : booking.getId())
			.setType(event.type().name())
			.setContentHash(hash)
			.setDeviceRecordedAt(plausible ? event.deviceRecordedAt() : null)
			.setOffline(Boolean.TRUE.equals(event.offline()))
			.setResult("APPLIED")
			.setReceivedAt(now));
		if (!isNew) {
			return again(event.eventId(), hash);
		}
		Answer answer = given != null ? given
				: plausible ? decide(ride, driverId, booking, event, progress, now)
						: Answer.no(RejectionCode.TIMESTAMP_IMPLAUSIBLE);
		if (answer != Answer.YES) {
			events.answer(event.eventId(), answer.code() == null ? null : answer.code().name(), answer.flag());
		}
		return new EventResult(event.eventId(),
				answer.code() == null ? EventOutcome.APPLIED : EventOutcome.REJECTED, answer.code(),
				answer.flag() == null ? null : true);
	}

	private EventResult again(UUID eventId, String hash) {
		DriverRideEventsRecord known = events.get(eventId);
		if (!MessageDigest.isEqual(known.getContentHash().getBytes(StandardCharsets.US_ASCII),
				hash.getBytes(StandardCharsets.US_ASCII))) {
			return new EventResult(eventId, EventOutcome.REJECTED, RejectionCode.EVENT_ID_REUSED, null);
		}
		if (known.getCode() != null) {
			// Not DUPLICATE: the phone would take it for applied.
			return new EventResult(eventId, EventOutcome.REJECTED, RejectionCode.valueOf(known.getCode()), null);
		}
		return new EventResult(eventId, EventOutcome.DUPLICATE, null, known.getFlag() == null ? null : true);
	}

	private Answer decide(Ride ride, UUID driverId, BookingsRecord booking, RideEvent event, Progress progress,
			Instant now) {
		boolean onItsWay = ride.status() == RideStatus.IN_PROGRESS;
		Instant at = event.deviceRecordedAt().truncatedTo(ChronoUnit.MICROS);
		RideEventType type = event.type();
		boolean aboutAStop = type == RideEventType.ARRIVED_AT_STOP || type == RideEventType.DEPARTED_STOP;
		if ((aboutAStop ? event.stopSeq() : event.bookingId()) == null) {
			return Answer.no(RejectionCode.VALIDATION_FAILED);
		}
		if (aboutAStop ? stop(ride, event.stopSeq()) == null : booking == null) {
			return Answer.no(RejectionCode.NOT_FOUND);
		}
		// Leaving a stop and getting off need a ride that has started; the rest also happens while it gets ready.
		boolean needsStart = type == RideEventType.DEPARTED_STOP || type == RideEventType.DROPPED_OFF;
		if (!onItsWay && (needsStart || ride.status() != RideStatus.READY_TO_DEPART)) {
			return Answer.no(RejectionCode.INVALID_STATE);
		}
		return switch (type) {
			case ARRIVED_AT_STOP -> {
				runs.arrived(ride.id(), event.stopSeq(), at);
				yield Answer.YES;
			}
			case DEPARTED_STOP -> {
				runs.departed(ride.id(), event.stopSeq(), at);
				yield Answer.YES;
			}
			case BOARDED -> board(driverId, booking, event, at, now);
			case NO_SHOW -> noShow(ride, driverId, booking, event, progress, at, now);
			case CASH_COLLECTED -> cash(driverId, booking, event, CashCollectionStatus.COLLECTED, at, now);
			case CASH_NOT_COLLECTED -> cash(driverId, booking, event, CashCollectionStatus.NOT_COLLECTED, at, now);
			case DROPPED_OFF -> dropOff(driverId, booking, at, now);
		};
	}

	private Answer board(UUID driverId, BookingsRecord booking, RideEvent event, Instant at, Instant now) {
		BoardingMethod method = event.method();
		if (method == null || method != BoardingMethod.MANUAL && event.code() == null) {
			return Answer.no(RejectionCode.VALIDATION_FAILED);
		}
		if (!is(booking, BookingStatus.CONFIRMED)) {
			return Answer.no(RejectionCode.INVALID_STATE);
		}
		if (method != BoardingMethod.MANUAL && !codeIsRight(booking, event, at)) {
			return Answer.no(RejectionCode.CODE_INVALID);
		}
		return done(transitions.board(booking, driverId, method, Boolean.TRUE.equals(event.offline()), at, now));
	}

	/** Four digits can be tried out, so after some wrong codes a right one does not count any more. */
	private boolean codeIsRight(BookingsRecord booking, RideEvent event, Instant at) {
		if (events.rejected(booking.getId(), RejectionCode.CODE_INVALID.name()) >= run.codeTries()) {
			return false;
		}
		return event.method() == BoardingMethod.PIN
				? codes.isPin(event.code(), booking.getId(), booking.getBoardingPinEnc())
				: codes.isQrPayload(event.code(), booking.getId(), booking.getRideId(), booking.getSeats(), at);
	}

	private Answer noShow(Ride ride, UUID driverId, BookingsRecord booking, RideEvent event, Progress progress,
			Instant at, Instant now) {
		if (!is(booking, BookingStatus.CONFIRMED)) {
			return Answer.no(RejectionCode.INVALID_STATE);
		}
		StopProgress stop = progress == null ? null : Approach.stop(progress, booking.getPickupSeq()).orElse(null);
		String flag;
		if (stop != null && stop.waitsUntil() == null && stop.passed()) {
			// The vehicle went by and nobody recorded an arrival. Without this the ride could never be completed.
			flag = "ARRIVAL_NOT_RECORDED";
		}
		else if (stop == null || stop.waitsUntil() == null || at.isBefore(stop.waitsUntil())) {
			return Answer.no(RejectionCode.GRACE_NOT_OVER);
		}
		else if (event.location() == null) {
			flag = "NO_LOCATION";
		}
		else {
			LatLng place = places.findAll(Set.of(booking.getPickupPlaceId())).get(booking.getPickupPlaceId()).location();
			flag = metres(event.location(), place) > run.noShowDistanceM() ? "FAR_FROM_STOP" : null;
		}
		return transitions.noShow(booking, driverId, flag, at, now) ? new Answer(null, flag)
				: Answer.no(RejectionCode.INVALID_STATE);
	}

	/** Once recorded it can be corrected to the opposite until the ride is completed. */
	private Answer cash(UUID driverId, BookingsRecord booking, RideEvent event, CashCollectionStatus to, Instant at,
			Instant now) {
		CashCollectionStatus from = CashCollectionStatus.valueOf(booking.getCashCollectionStatus());
		boolean open = from == CashCollectionStatus.PENDING || from == CashCollectionStatus.COLLECTED
				|| from == CashCollectionStatus.NOT_COLLECTED;
		if (!is(booking, BookingStatus.BOARDED) && !is(booking, BookingStatus.COMPLETED) || !open || from == to) {
			return Answer.no(RejectionCode.INVALID_STATE);
		}
		if (to == CashCollectionStatus.COLLECTED
				&& !Objects.equals(event.amountMinor(), booking.getPassengerPayableMinor())) {
			return Answer.no(RejectionCode.CASH_AMOUNT_MISMATCH);
		}
		return done(transitions.cash(booking, driverId, to, at, now));
	}

	private Answer dropOff(UUID driverId, BookingsRecord booking, Instant at, Instant now) {
		if (!is(booking, BookingStatus.BOARDED)) {
			return Answer.no(RejectionCode.INVALID_STATE);
		}
		if (CashCollectionStatus.PENDING.name().equals(booking.getCashCollectionStatus())) {
			return Answer.no(RejectionCode.CASH_NOT_RECORDED);
		}
		return done(transitions.dropOff(booking, driverId, null, at, now));
	}

	/** Without the code, which must not be stored in any form, and without {@code offline}, which a retry may change. */
	private String hash(UUID driverId, UUID rideId, RideEvent event) {
		String content = Stream
			.of(driverId, rideId, event.type(), event.deviceRecordedAt(), event.location(), event.stopSeq(),
					event.bookingId(), event.method(), event.amountMinor())
			.map(String::valueOf)
			.collect(Collectors.joining("|"));
		return cipher.keyedHash(content, HASH_PURPOSE);
	}

	private static Stop stop(Ride ride, int seq) {
		return ride.stops().stream().filter(stop -> stop.seq() == seq).findFirst().orElse(null);
	}

	private static boolean is(BookingsRecord booking, BookingStatus status) {
		return status.name().equals(booking.getStatus());
	}

	private static Answer done(boolean changed) {
		return changed ? Answer.YES : Answer.no(RejectionCode.INVALID_STATE);
	}

	/** On a flat map, which is exact enough within a city. */
	private static double metres(LatLng a, LatLng b) {
		double north = a.lat() - b.lat();
		double east = (a.lng() - b.lng()) * Math.cos(Math.toRadians(b.lat()));
		return Math.hypot(north, east) * METRES_PER_DEGREE;
	}

	/** @param code why not, or {@code null}; {@code flag} why somebody should look at it, or {@code null} */
	private record Answer(RejectionCode code, String flag) {

		static final Answer YES = new Answer(null, null);

		static Answer no(RejectionCode code) {
			return new Answer(code, null);
		}

	}

}
