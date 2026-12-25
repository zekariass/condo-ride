package com.condoride.api.booking.application;

import java.security.SecureRandom;
import java.time.Clock;
import java.time.Instant;
import java.time.format.DateTimeParseException;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

import com.condoride.api.booking.application.Bookability.Trip;
import com.condoride.api.booking.application.BookingCommands.Cancellation;
import com.condoride.api.booking.application.BookingCommands.NewBooking;
import com.condoride.api.booking.application.BookingTypes.CancelledBy;
import com.condoride.api.booking.application.BookingTypes.CashCollectionStatus;
import com.condoride.api.booking.application.BookingTypes.ParticipationType;
import com.condoride.api.booking.application.BookingTypes.PaymentMethod;
import com.condoride.api.booking.application.BookingTypes.PaymentStatus;
import com.condoride.api.booking.application.BookingTypes.Scope;
import com.condoride.api.booking.application.BookingViews.Booking;
import com.condoride.api.booking.application.BookingViews.CancellationPreview;
import com.condoride.api.booking.infrastructure.BookingStore;
import com.condoride.api.booking.infrastructure.BookingStore.Position;
import com.condoride.api.platform.id.Ids;
import com.condoride.api.platform.web.paging.CursorPage;
import com.condoride.api.platform.web.paging.Cursors;
import com.condoride.api.platform.web.problem.ApiException;
import com.condoride.api.platform.web.problem.ErrorCode;
import com.condoride.api.pricing.application.Fares;
import com.condoride.api.pricing.application.Fares.Price;
import com.condoride.api.pricing.application.Fares.Quote;
import com.condoride.api.ride.application.RideRuns;
import com.condoride.api.ride.application.RideRuns.Progress;
import com.condoride.api.ride.application.RideStatus;
import com.condoride.api.ride.application.Rides;
import com.condoride.api.ride.application.Rides.Ride;
import com.condoride.jooq.booking.tables.records.BookingsRecord;

import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * A passenger's bookings (API specification §2.4, §3.5). Somebody else's booking is {@code NOT_FOUND}.
 *
 * <p>Locks are always taken in this order: passenger, ride, booking rows, segments. The passenger's lock keeps two
 * bookings of one person from passing the overlap check at the same time on different rides; the ride's lock orders
 * everything that happens on a ride.
 */
@Service
public class Bookings {

	/** Without characters that look alike: 0 O, 1 I L. */
	private static final String CODE_ALPHABET = "23456789ABCDEFGHJKMNPQRSTUVWXYZ";

	private static final int CODE_ATTEMPTS = 10;

	private static final SecureRandom RANDOM = new SecureRandom();

	private final Rides rides;

	private final RideRuns runs;

	private final Fares fares;

	private final Bookability bookability;

	private final CashEligibility cash;

	private final CancellationTerms cancellation;

	private final BoardingCodes boarding;

	private final BookingTransitions transitions;

	private final BookingStore bookings;

	private final BookingAssembler views;

	private final RunProperties run;

	private final TransactionTemplate tx;

	private final Clock clock;

	Bookings(Rides rides, RideRuns runs, Fares fares, Bookability bookability, CashEligibility cash,
			CancellationTerms cancellation, BoardingCodes boarding, BookingTransitions transitions, BookingStore bookings,
			BookingAssembler views, RunProperties run, TransactionTemplate tx, Clock clock) {
		this.rides = rides;
		this.runs = runs;
		this.run = run;
		this.fares = fares;
		this.bookability = bookability;
		this.cash = cash;
		this.cancellation = cancellation;
		this.boarding = boarding;
		this.transitions = transitions;
		this.bookings = bookings;
		this.views = views;
		this.tx = tx;
		this.clock = clock;
	}

	/**
	 * Cash only, so the booking is CONFIRMED at once; on a ride that is already on its way it waits for the driver's
	 * answer. The passenger pays what the quote says.
	 */
	public Booking create(UUID passengerId, NewBooking request) {
		if (request.paymentMethod() != PaymentMethod.CASH) {
			throw new ApiException(ErrorCode.PAYMENT_METHOD_NOT_ALLOWED);
		}
		// A quote never changes, so it can be read before the locks.
		Quote quote = fares.findQuote(request.fareQuoteId())
			.filter(found -> found.passengerId().equals(passengerId))
			.orElseThrow(() -> new ApiException(ErrorCode.NOT_FOUND));
		Booking booking = create(passengerId, request, quote);
		if (booking == null) {
			// It started between the two readings. Now it is on its way, and stays so.
			booking = create(passengerId, request, quote);
		}
		if (booking == null) {
			throw new ApiException(ErrorCode.PICKUP_NOT_REACHABLE);
		}
		return booking;
	}

	/** @return {@code null}, with nothing done, when the ride turns out to be on its way and its progress is unknown */
	private Booking create(UUID passengerId, NewBooking request, Quote quote) {
		// Before the locks (see Bookability#check); empty unless the ride is about to start or on its way.
		Map<UUID, Progress> progress = runs.progress(Set.of(quote.rideId()));
		return tx.execute(status -> {
			bookings.lockPassenger(passengerId);
			Ride ride = rides.lock(quote.rideId()).orElseThrow(() -> new ApiException(ErrorCode.NOT_FOUND));
			// After waiting for the locks: the cutoff and the quote may have passed meanwhile.
			Instant now = now();
			// First, because it is the most useful answer to somebody whose first booking did succeed.
			bookability.requireNoOtherBooking(ride, passengerId);
			if (ride.status() == RideStatus.IN_PROGRESS && !progress.containsKey(ride.id())) {
				return null;
			}
			requireUsable(quote, now);
			Trip trip = bookability.check(ride, passengerId, quote.section().fromPlaceId(),
					quote.section().toPlaceId(), progress.get(ride.id()), now);
			bookability.requireFreeTime(trip, passengerId);
			if (!ride.cashAllowed()) {
				throw new ApiException(ErrorCode.PAYMENT_METHOD_NOT_ALLOWED);
			}
			if (!cash.mayTakeCash(ride.driverId())) {
				throw new ApiException(ErrorCode.CASH_NOT_AVAILABLE);
			}
			List<Integer> segments = rides.reserve(ride.id(), trip.pickup().seq(), trip.dropoff().seq(),
					quote.seats());
			BookingsRecord booking = insert(cashBooking(passengerId, request, quote, trip, now));
			bookings.insertAllocations(booking, segments);
			if (trip.approach() == null) {
				transitions.confirmed(booking, now);
			}
			else {
				transitions.requested(booking, ride.driverId(), now);
			}
			return views.booking(booking, progress);
		});
	}

	/** Upcoming: soonest first. Past, ended and cancelled ones: newest first. */
	public CursorPage<Booking> list(UUID passengerId, Scope scope, String cursor, Integer limit) {
		int size = Cursors.limit(limit);
		List<BookingsRecord> rows = bookings.page(passengerId, scope == Scope.UPCOMING, position(cursor),
				size + 1);
		if (rows.size() <= size) {
			return CursorPage.last(views.bookings(rows));
		}
		List<BookingsRecord> items = rows.subList(0, size);
		BookingsRecord last = items.getLast();
		return new CursorPage<>(views.bookings(items),
				Cursors.encode(last.getPickupAt().toString(), last.getId().toString()));
	}

	public Booking get(UUID passengerId, UUID bookingId) {
		return views.booking(own(passengerId, bookingId));
	}

	public CancellationPreview previewCancellation(UUID passengerId, UUID bookingId) {
		BookingsRecord booking = own(passengerId, bookingId);
		Ride ride = rides.find(booking.getRideId()).orElseThrow();
		requireCancellable(booking, ride);
		return cancellation.preview(booking, ride.departureAt());
	}

	/**
	 * Before the ride starts, or while a request to join waits for the driver, under the conditions of the preview. The
	 * seats are free again when it returns.
	 */
	public Booking cancel(UUID passengerId, UUID bookingId, Cancellation request) {
		UUID rideId = own(passengerId, bookingId).getRideId();
		String reason = request.reason() == null || request.reason().isBlank() ? null : request.reason().strip();
		return tx.execute(status -> {
			Ride ride = rides.lock(rideId).orElseThrow();
			BookingsRecord booking = own(passengerId, bookingId);
			requireCancellable(booking, ride);
			Instant now = now();
			cancellation.requireAgreed(booking, ride.departureAt(), request.previewToken(), now);
			if (!transitions.cancel(booking, CancelledBy.PASSENGER, passengerId, reason, "PASSENGER_CANCELLED", now)) {
				throw new ApiException(ErrorCode.INVALID_STATE, "problem.booking.notCancellable");
			}
			return views.booking(own(passengerId, bookingId), Map.of());
		});
	}

	private void requireUsable(Quote quote, Instant now) {
		if (!now.isBefore(quote.expiresAt())) {
			throw new ApiException(ErrorCode.QUOTE_EXPIRED);
		}
		if (bookings.quoteUsed(quote.id())) {
			throw new ApiException(ErrorCode.QUOTE_EXPIRED, "problem.booking.quoteUsed");
		}
	}

	private static void requireCancellable(BookingsRecord booking, Ride ride) {
		if (!cancellable(booking, ride)) {
			throw new ApiException(ErrorCode.INVALID_STATE, "problem.booking.notCancellable");
		}
	}

	static boolean cancellable(BookingsRecord booking, Ride ride) {
		BookingStatus status = BookingStatus.valueOf(booking.getStatus());
		return BookingStatus.CANCELLABLE.contains(status) && RideStatus.NOT_STARTED.contains(ride.status())
				|| status == BookingStatus.PENDING_DRIVER_APPROVAL && ride.status() == RideStatus.IN_PROGRESS;
	}

	private BookingsRecord cashBooking(UUID passengerId, NewBooking request, Quote quote, Trip trip, Instant now) {
		Price price = quote.price();
		UUID id = Ids.newId();
		boolean enRoute = trip.approach() != null;
		return new BookingsRecord().setId(id)
			.setRideId(trip.ride().id())
			.setBookerUserId(passengerId)
			.setStatus((enRoute ? BookingStatus.PENDING_DRIVER_APPROVAL : BookingStatus.CONFIRMED).name())
			.setParticipationType((enRoute ? ParticipationType.EN_ROUTE : ParticipationType.ADVANCE).name())
			.setSeats((short) quote.seats())
			.setPickupSeq((short) trip.pickup().seq())
			.setDropoffSeq((short) trip.dropoff().seq())
			.setPickupPlaceId(trip.pickup().placeId())
			.setDropoffPlaceId(trip.dropoff().placeId())
			.setPickupRouteOffsetM(trip.pickup().offsetM())
			.setDropoffRouteOffsetM(trip.dropoff().offsetM())
			.setPickupAt(trip.pickupAt())
			.setDropoffAt(trip.dropoffAt())
			.setSource(request.source().name())
			.setSearchId(request.searchId())
			.setFareQuoteId(quote.id())
			.setFarePerSeatMinor(price.farePerSeat().amountMinor())
			.setFareTotalMinor(price.total().amountMinor())
			.setPlatformDiscountMinor(price.platformDiscount().amountMinor())
			.setTaxMinor(price.tax().amountMinor())
			.setPassengerPayableMinor(price.payable().amountMinor())
			.setCurrency(price.total().currency())
			.setCommissionRuleId(price.commissionRuleId())
			.setCommissionRateBps(price.commissionRateBps())
			.setCommissionMinor(price.commission().amountMinor())
			.setPaymentMethod(PaymentMethod.CASH.name())
			.setPaymentStatus(PaymentStatus.NOT_REQUIRED.name())
			.setCashCollectionStatus(CashCollectionStatus.PENDING.name())
			.setBoardingPinEnc(boarding.newPin(id))
			.setPolicyVersions(cancellation.snapshot())
			.setCreatedAt(now)
			.setConfirmedAt(enRoute ? null : now)
			.setDriverResponseExpiresAt(enRoute ? answerBy(trip.approach(), now) : null)
			.setVersion(0);
	}

	/** The driver gets a fixed time, but must answer before the vehicle is nearly there. */
	private Instant answerBy(Approach approach, Instant now) {
		Instant usual = now.plus(run.driverResponse());
		Instant latest = approach.pickupAt().minus(run.answerLead());
		return latest.isBefore(usual) ? latest : usual;
	}

	/** With a free code: there are 28 million, so a second attempt is already rare. */
	private BookingsRecord insert(BookingsRecord booking) {
		for (int attempt = 0; attempt < CODE_ATTEMPTS; attempt++) {
			if (bookings.insert(booking.setCode(newCode()))) {
				return booking;
			}
		}
		throw new IllegalStateException("no free booking code found");
	}

	private static String newCode() {
		StringBuilder code = new StringBuilder("CR-");
		for (int i = 0; i < 5; i++) {
			code.append(CODE_ALPHABET.charAt(RANDOM.nextInt(CODE_ALPHABET.length())));
		}
		return code.toString();
	}

	private BookingsRecord own(UUID passengerId, UUID bookingId) {
		return bookings.find(bookingId)
			.filter(booking -> booking.getBookerUserId().equals(passengerId))
			.orElseThrow(() -> new ApiException(ErrorCode.NOT_FOUND));
	}

	/** Microseconds, as stored, so the answer equals what is read later. */
	private Instant now() {
		return clock.instant().truncatedTo(ChronoUnit.MICROS);
	}

	private static Position position(String cursor) {
		if (cursor == null || cursor.isBlank()) {
			return null;
		}
		List<String> parts = Cursors.decode(cursor, 2);
		try {
			return new Position(Instant.parse(parts.get(0)), UUID.fromString(parts.get(1)));
		}
		catch (DateTimeParseException | IllegalArgumentException ex) {
			throw new ApiException(ErrorCode.VALIDATION_FAILED, "problem.cursor.invalid");
		}
	}

}
