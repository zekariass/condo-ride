package com.condoride.api.booking.application;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicReference;
import java.util.stream.Collectors;
import java.util.stream.Stream;

import com.condoride.api.booking.application.BookingTypes.PaymentMethod;
import com.condoride.api.booking.application.DriverRunViews.JoinDecision;
import com.condoride.api.booking.application.DriverRunViews.JoinRequest;
import com.condoride.api.booking.application.DriverRunViews.JoinRequests;
import com.condoride.api.booking.application.DriverRunViews.JoinStop;
import com.condoride.api.booking.infrastructure.BookingStore;
import com.condoride.api.geo.application.PlaceService;
import com.condoride.api.geo.application.PlaceView;
import com.condoride.api.identity.application.AccountDirectory;
import com.condoride.api.identity.application.AccountDirectory.Contact;
import com.condoride.api.platform.money.Money;
import com.condoride.api.platform.web.problem.ApiException;
import com.condoride.api.platform.web.problem.ErrorCode;
import com.condoride.api.ride.application.RideRuns;
import com.condoride.api.ride.application.RideRuns.Progress;
import com.condoride.api.ride.application.RideStatus;
import com.condoride.api.ride.application.Rides;
import com.condoride.api.ride.application.Rides.Ride;
import com.condoride.jooq.booking.tables.records.BookingsRecord;

import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * The driver's answers to passengers who ask to join a ride on its way (technical design §8.3). Nobody is ever added
 * without one.
 *
 * <p>Accepting, rejecting, expiring and withdrawing all lock the ride first and then change the booking only if it is
 * still pending, so exactly one of them wins and the seats come back at most once.
 */
@Service
public class JoinRequestDesk {

	private final Rides rides;

	private final RideRuns runs;

	private final CashEligibility cash;

	private final BookingStore bookings;

	private final BookingTransitions transitions;

	private final PlaceService places;

	private final AccountDirectory accounts;

	private final RunProperties run;

	private final TransactionTemplate tx;

	private final Clock clock;

	private final Duration holdToJoin;

	JoinRequestDesk(Rides rides, RideRuns runs, CashEligibility cash, BookingStore bookings,
			BookingTransitions transitions, PlaceService places, AccountDirectory accounts, RunProperties run,
			BookingProperties properties, TransactionTemplate tx, Clock clock) {
		this.holdToJoin = properties.onlinePayments().holdToJoin();
		this.rides = rides;
		this.runs = runs;
		this.cash = cash;
		this.bookings = bookings;
		this.transitions = transitions;
		this.places = places;
		this.accounts = accounts;
		this.run = run;
		this.tx = tx;
		this.clock = clock;
	}

	/** Requests that can still be answered, soonest pickup first. */
	public JoinRequests open(UUID driverId, UUID rideId) {
		DriversRide.of(rides.find(rideId), driverId);
		Instant now = clock.instant();
		List<BookingsRecord> pending = bookings.onRide(rideId, Set.of(BookingStatus.PENDING_DRIVER_APPROVAL))
			.stream()
			.filter(booking -> now.isBefore(booking.getDriverResponseExpiresAt()))
			.toList();
		Progress progress = pending.isEmpty() ? null : runs.progress(Set.of(rideId)).get(rideId);
		if (progress == null) {
			return new JoinRequests(now, List.of());
		}
		Map<UUID, PlaceView> byPlace = places.findAll(pending.stream()
			.flatMap(booking -> Stream.of(booking.getPickupPlaceId(), booking.getDropoffPlaceId()))
			.collect(Collectors.toSet()));
		Map<UUID, Contact> contacts = accounts
			.contacts(pending.stream().map(BookingsRecord::getBookerUserId).collect(Collectors.toSet()));
		return new JoinRequests(now,
				pending.stream()
					.map(booking -> request(booking, progress, byPlace, contacts.get(booking.getBookerUserId())))
					.sorted(Comparator.comparing(JoinRequest::estimatedPickupAt).thenComparing(JoinRequest::expiresAt))
					.toList());
	}

	/**
	 * Who pays in cash has the seat now; who pays online has it when the payment is there, and a short time for that.
	 * Checks once more whether the passenger can still be collected. If not, the request ends here, and the driver is
	 * told {@code PICKUP_NOT_REACHABLE}.
	 */
	public JoinDecision accept(UUID driverId, UUID bookingId) {
		UUID rideId = own(driverId, bookingId).getRideId();
		// Before the lock (see Bookability#check); passed stops are compared again below.
		Progress progress = runs.progress(Set.of(rideId)).get(rideId);
		AtomicReference<BookingStatus> accepted = new AtomicReference<>();
		// A refusal that ends the request must be committed, so it is returned and thrown afterwards.
		ErrorCode refusal = tx.execute(status -> {
			Ride ride = rides.lock(rideId).orElseThrow();
			BookingsRecord booking = pending(bookingId);
			Instant now = now();
			if (!now.isBefore(booking.getDriverResponseExpiresAt())) {
				transitions.expire(booking, "DRIVER_RESPONSE_EXPIRED", now);
				return ErrorCode.INVALID_STATE;
			}
			Approach approach = ride.status() != RideStatus.IN_PROGRESS ? null
					: Bookability
						.approach(ride, progress, booking.getPickupSeq(), booking.getDropoffSeq(), run.answerLead(), now)
						.orElse(null);
			if (approach == null) {
				transitions.expire(booking, "PICKUP_NOT_REACHABLE", now);
				return ErrorCode.PICKUP_NOT_REACHABLE;
			}
			boolean inCash = PaymentMethod.CASH.name().equals(booking.getPaymentMethod());
			// Asked before the platform switched cash off: accepting would be a new cash booking.
			if (inCash && !ride.cashAllowed()) {
				throw new ApiException(ErrorCode.PAYMENT_METHOD_NOT_ALLOWED);
			}
			if (inCash && !cash.mayTakeCash(driverId)) {
				throw new ApiException(ErrorCode.CASH_NOT_AVAILABLE);
			}
			if (!transitions.accept(booking, driverId, inCash ? null : payBy(approach, now), now)) {
				throw notPending();
			}
			accepted.set(inCash ? BookingStatus.CONFIRMED : BookingStatus.HELD);
			return null;
		});
		if (refusal == ErrorCode.INVALID_STATE) {
			throw notPending();
		}
		if (refusal != null) {
			throw new ApiException(refusal);
		}
		return new JoinDecision(bookingId, accepted.get());
	}

	/** The driver has to know before the stop whether to stop there. */
	private Instant payBy(Approach approach, Instant now) {
		Instant usual = now.plus(holdToJoin);
		return approach.pickupAt().isBefore(usual) ? approach.pickupAt().truncatedTo(ChronoUnit.MICROS) : usual;
	}

	/** @param reason for the history; the passenger does not see it */
	public JoinDecision reject(UUID driverId, UUID bookingId, String reason) {
		UUID rideId = own(driverId, bookingId).getRideId();
		String words = reason == null || reason.isBlank() ? null : reason.strip();
		tx.executeWithoutResult(status -> {
			rides.lock(rideId).orElseThrow();
			if (!transitions.reject(pending(bookingId), driverId, words, now())) {
				throw notPending();
			}
		});
		return new JoinDecision(bookingId, BookingStatus.REJECTED);
	}

	/** Somebody else's booking does not exist for a driver. */
	private BookingsRecord own(UUID driverId, UUID bookingId) {
		BookingsRecord booking = bookings.find(bookingId).orElseThrow(() -> new ApiException(ErrorCode.NOT_FOUND));
		DriversRide.of(rides.find(booking.getRideId()), driverId);
		return booking;
	}

	private BookingsRecord pending(UUID bookingId) {
		return bookings.find(bookingId)
			.filter(booking -> BookingStatus.PENDING_DRIVER_APPROVAL.name().equals(booking.getStatus()))
			.orElseThrow(JoinRequestDesk::notPending);
	}

	private static ApiException notPending() {
		return new ApiException(ErrorCode.INVALID_STATE, "problem.booking.requestNotPending");
	}

	private static JoinRequest request(BookingsRecord booking, Progress progress, Map<UUID, PlaceView> places,
			Contact contact) {
		int pickupSeq = booking.getPickupSeq();
		return new JoinRequest(booking.getId(), contact == null ? null : contact.firstName(), booking.getSeats(),
				stop(pickupSeq, places.get(booking.getPickupPlaceId())),
				stop(booking.getDropoffSeq(), places.get(booking.getDropoffPlaceId())),
				new Money(booking.getPassengerPayableMinor(), booking.getCurrency()),
				PaymentMethod.valueOf(booking.getPaymentMethod()), Approach.stopsAway(progress, pickupSeq),
				Approach.stop(progress, pickupSeq)
					.map(stop -> Approach.at(stop, booking.getPickupAt()))
					.orElse(booking.getPickupAt()),
				booking.getDriverResponseExpiresAt());
	}

	private static JoinStop stop(int seq, PlaceView place) {
		return new JoinStop(seq, place.id(), place.nameEn(), place.nameAm());
	}

	private Instant now() {
		return clock.instant().truncatedTo(ChronoUnit.MICROS);
	}

}
