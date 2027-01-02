package com.condoride.api.booking.application;

import java.security.SecureRandom;
import java.time.Clock;
import java.time.Instant;
import java.time.format.DateTimeParseException;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;

import com.condoride.api.booking.application.Bookability.Trip;
import com.condoride.api.booking.application.BookingCommands.BlockPickup;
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
import com.condoride.api.booking.application.RepeatTypes.PauseReason;
import com.condoride.api.booking.infrastructure.BookingStore;
import com.condoride.api.booking.infrastructure.BookingStore.Position;
import com.condoride.api.platform.id.Ids;
import com.condoride.api.platform.money.Money;
import com.condoride.api.platform.web.paging.CursorPage;
import com.condoride.api.platform.web.paging.Cursors;
import com.condoride.api.platform.web.problem.ApiException;
import com.condoride.api.platform.web.problem.ErrorCode;
import com.condoride.api.platform.web.problem.FieldErrors;
import com.condoride.api.pricing.application.Fares;
import com.condoride.api.pricing.application.Fares.Price;
import com.condoride.api.pricing.application.Fares.Quote;
import com.condoride.api.ride.application.RideRuns;
import com.condoride.api.ride.application.RideRuns.Progress;
import com.condoride.api.ride.application.RideStatus;
import com.condoride.api.ride.application.Rides;
import com.condoride.api.ride.application.Rides.Ride;
import com.condoride.jooq.booking.tables.records.BookingsRecord;
import com.condoride.jooq.booking.tables.records.RecurringSeatBookingsRecord;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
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

	private static final int CODE_LENGTH = 5;

	private static final int CODE_ATTEMPTS = 10;

	/** The source of a booking that a repeating one made; clients cannot send it. */
	private static final String RECURRING = "RECURRING";

	/** Of a first booking; later ones take over what the passenger last had. */
	private static final short WALK_MINUTES = 10;

	private static final SecureRandom RANDOM = new SecureRandom();

	private final Rides rides;

	private final RideRuns runs;

	private final Fares fares;

	private final Bookability bookability;

	private final BlockPickups blocks;

	private final CashEligibility cash;

	private final CancellationTerms cancellation;

	private final BoardingCodes boarding;

	private final BookingTransitions transitions;

	private final BookingStore bookings;

	private final RepeatedRides repeated;

	private final BookingAssembler views;

	private final RunProperties run;

	private final BookingProperties properties;

	private final JoiningRules joining;

	private final TransactionTemplate tx;

	private final Clock clock;

	Bookings(Rides rides, RideRuns runs, Fares fares, Bookability bookability, BlockPickups blocks, CashEligibility cash,
			CancellationTerms cancellation, BoardingCodes boarding, BookingTransitions transitions, BookingStore bookings,
			RepeatedRides repeated, BookingAssembler views, RunProperties run, BookingProperties properties,
			JoiningRules joining,
			TransactionTemplate tx, Clock clock) {
		this.rides = rides;
		this.runs = runs;
		this.run = run;
		this.properties = properties;
		this.joining = joining;
		this.fares = fares;
		this.bookability = bookability;
		this.blocks = blocks;
		this.cash = cash;
		this.cancellation = cancellation;
		this.boarding = boarding;
		this.transitions = transitions;
		this.bookings = bookings;
		this.repeated = repeated;
		this.views = views;
		this.tx = tx;
		this.clock = clock;
	}

	/**
	 * With cash the booking is CONFIRMED at once. Paid online, the seats are HELD until the payment is there
	 * ({@link SeatPayments}). On a ride that is already on its way the driver is asked first. The passenger pays what the
	 * quote says.
	 */
	public Booking create(UUID passengerId, NewBooking request) {
		if (request.paymentMethod() == PaymentMethod.WALLET) {
			throw new ApiException(ErrorCode.PAYMENT_METHOD_NOT_ALLOWED);
		}
		// A quote never changes, so it can be read before the locks.
		Quote quote = fares.findQuote(request.fareQuoteId())
			.filter(found -> found.passengerId().equals(passengerId))
			.orElseThrow(() -> new ApiException(ErrorCode.NOT_FOUND));
		if (quote.price().pickupSurcharge().isZero() != (request.blockPickup() == null)) {
			throw FieldErrors.of("blockPickup", "must be given exactly when the quote was asked with one");
		}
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
			if (request.blockPickup() != null) {
				trip = trip.fromBlock(blocks.require(ride, trip.pickup().placeId(), request.blockPickup()).detour());
			}
			BookingsRecord booking = take(trip, quote, request.blockPickup(), new Origin(request.source().name(), request.searchId(), null),
					request.paymentMethod(), now);
			return views.booking(booking, progress);
		});
	}

	/**
	 * One day of a repeating booking (technical design §10.4), at the price of this moment and only as agreed. Never on a
	 * ride that has started: joining one needs the driver's answer and is always the passenger's own request.
	 *
	 * @param repeat as read under the passenger's lock, which the caller holds, and {@code ride} locked after it
	 * @throws NotAgreed for another time or a higher price than the passenger agreed to; like any other refusal it ends
	 * the transaction
	 */
	@Transactional(propagation = Propagation.MANDATORY)
	BookingsRecord createRepeated(RecurringSeatBookingsRecord repeat, Ride ride, Instant now) {
		UUID passengerId = repeat.getPassengerUserId();
		bookability.requireNoOtherBooking(ride, passengerId);
		if (!RideStatus.NOT_STARTED.contains(ride.status())) {
			throw new ApiException(ErrorCode.RIDE_NOT_BOOKABLE);
		}
		Trip trip = bookability.check(ride, passengerId, repeat.getPickupPlaceId(), repeat.getDropoffPlaceId(), null, now);
		if (!Bookability.leavesAt(ride, repeat.getAgreedDepartureTime())) {
			throw new NotAgreed(PauseReason.TIME_CHANGED);
		}
		Quote quote = fares.quote(passengerId, ride.id(), trip.section(), repeat.getSeats());
		Money payable = quote.price().payable();
		if (!payable.currency().equals(repeat.getCurrency()) || payable.amountMinor() > repeat.getAgreedPayableMinor()) {
			throw new NotAgreed(PauseReason.FARE_CHANGED);
		}
		return take(trip, quote, null, new Origin(RECURRING, null, repeat.getId()), PaymentMethod.CASH, now);
	}

	/**
	 * Takes the seats and makes the booking: CONFIRMED for cash, HELD until it is paid online, or waiting for the driver on
	 * a ride on its way. The passenger and the ride are locked, and the trip has been checked under these locks.
	 */
	private BookingsRecord take(Trip trip, Quote quote, BlockPickup block, Origin origin, PaymentMethod method,
			Instant now) {
		Ride ride = trip.ride();
		bookability.requireFreeTime(trip, quote.passengerId());
		boolean inCash = method == PaymentMethod.CASH;
		if (!(inCash ? ride.cashAllowed() : ride.digitalAllowed())) {
			throw new ApiException(ErrorCode.PAYMENT_METHOD_NOT_ALLOWED);
		}
		if (inCash && !cash.mayTakeCash(ride.driverId())) {
			throw new ApiException(ErrorCode.CASH_NOT_AVAILABLE);
		}
		List<Integer> segments = rides.reserve(ride.id(), trip.pickup().seq(), trip.dropoff().seq(), quote.seats());
		BookingsRecord booking = insert(booking(quote, trip, block, origin, method, now));
		bookings.insertAllocations(booking, segments);
		switch (BookingStatus.valueOf(booking.getStatus())) {
			case CONFIRMED -> transitions.confirmed(booking, now);
			case HELD -> transitions.held(booking, now);
			default -> transitions.requested(booking, ride.driverId(), now);
		}
		return booking;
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
	 * Before the ride starts, or before the driver has accepted or the seat is paid, under the conditions of the preview. The
	 * seats are free again when it returns. A repeating booking leaves that day out from then on: its round holds the
	 * passenger's lock too, so it cannot take the seat again in between.
	 */
	public Booking cancel(UUID passengerId, UUID bookingId, Cancellation request) {
		UUID rideId = own(passengerId, bookingId).getRideId();
		String reason = request.reason() == null || request.reason().isBlank() ? null : request.reason().strip();
		return tx.execute(status -> {
			bookings.lockPassenger(passengerId);
			Ride ride = rides.lock(rideId).orElseThrow();
			BookingsRecord booking = own(passengerId, bookingId);
			requireCancellable(booking, ride);
			Instant now = now();
			Money fee = cancellation.requireAgreed(booking, ride.departureAt(), request.previewToken(), now);
			if (!transitions.cancel(booking, CancelledBy.PASSENGER, passengerId, reason, "PASSENGER_CANCELLED", fee,
					now)) {
				throw new ApiException(ErrorCode.INVALID_STATE, "problem.booking.notCancellable");
			}
			repeated.leaveOut(passengerId, rideId, now);
			return views.booking(own(passengerId, bookingId), Map.of());
		});
	}

	/**
	 * The one place that changes how long a passenger walks to the pickup. The reminder is then decided anew: one that
	 * was given up may be due after all, and one that was sent is not sent again, because its message exists. On a day of a repeating booking it holds for the later days
	 * too: those booked already, and through them those still to be booked. Its round holds the passenger's lock as well.
	 *
	 * @param walkMinutes {@code null}: no reminder to leave
	 */
	public Booking setLeaveReminder(UUID passengerId, UUID bookingId, Integer walkMinutes) {
		BookingsRecord booking = own(passengerId, bookingId);
		tx.executeWithoutResult(status -> {
			bookings.lockPassenger(passengerId);
			if (!bookings.setWalkMinutes(bookingId, walkMinutes)) {
				throw new ApiException(ErrorCode.INVALID_STATE, "problem.booking.notConfirmed");
			}
			if (booking.getRecurringSeatBookingId() != null) {
				bookings.setWalkMinutesAfter(booking, walkMinutes);
			}
		});
		return views.booking(own(passengerId, bookingId));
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
				|| BookingStatus.UNCONFIRMED.contains(status) && ride.status() == RideStatus.IN_PROGRESS;
	}

	private BookingsRecord booking(Quote quote, Trip trip, BlockPickup block, Origin origin, PaymentMethod method,
			Instant now) {
		Price price = quote.price();
		UUID id = Ids.newId();
		boolean enRoute = trip.approach() != null;
		boolean inCash = method == PaymentMethod.CASH;
		BookingStatus status = enRoute ? BookingStatus.PENDING_DRIVER_APPROVAL
				: inCash ? BookingStatus.CONFIRMED : BookingStatus.HELD;
		return new BookingsRecord().setId(id)
			.setRideId(trip.ride().id())
			.setBookerUserId(quote.passengerId())
			.setStatus(status.name())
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
			.setSource(origin.source())
			.setSearchId(origin.searchId())
			.setRecurringSeatBookingId(origin.repeatId())
			.setFareQuoteId(quote.id())
			.setFarePerSeatMinor(price.farePerSeat().amountMinor())
			.setFareTotalMinor(price.total().amountMinor())
			.setPlatformDiscountMinor(price.platformDiscount().amountMinor())
			.setTaxMinor(price.tax().amountMinor())
			.setPickupSurchargeMinor(price.pickupSurcharge().amountMinor())
			.setBlockLabel(block == null ? null : block.label().strip())
			.setBlockLocation(block == null ? null : block.location().toPoint())
			.setPassengerPayableMinor(price.payable().amountMinor())
			.setCurrency(price.total().currency())
			.setCommissionRuleId(price.commissionRuleId())
			.setCommissionRateBps(price.commissionRateBps())
			.setCommissionMinor(price.commission().amountMinor())
			.setPaymentMethod(method.name())
			.setPaymentStatus((inCash ? PaymentStatus.NOT_REQUIRED : PaymentStatus.PENDING).name())
			.setRefundedMinor(0L)
			.setCashCollectionStatus((inCash ? CashCollectionStatus.PENDING : CashCollectionStatus.NOT_APPLICABLE).name())
			.setBoardingPinEnc(boarding.newPin(id))
			.setPolicyVersions(cancellation.snapshot())
			.setWalkMinutes(block != null ? null : walkMinutes(quote.passengerId(), origin.repeatId()))
			.setCreatedAt(now)
			.setConfirmedAt(status == BookingStatus.CONFIRMED ? now : null)
			.setHoldExpiresAt(status == BookingStatus.HELD ? payBy(trip, now) : null)
			.setDriverResponseExpiresAt(enRoute ? answerBy(trip.approach(), now) : null)
			.setVersion(0);
	}

	/**
	 * As on the newest booking, also when the reminder is off there. A day of a repeating booking takes that of the day
	 * before it, because it is the same way to the same place.
	 */
	private Short walkMinutes(UUID passengerId, UUID repeatId) {
		Optional<BookingsRecord> newest = repeatId == null ? bookings.newest(passengerId)
				: bookings.lastDay(repeatId).or(() -> bookings.newest(passengerId));
		return newest.isPresent() ? newest.get().getWalkMinutes() : Short.valueOf(WALK_MINUTES);
	}

	/** The driver gets a fixed time, but must answer before the vehicle is nearly there. */
	private Instant answerBy(Approach approach, Instant now) {
		Instant usual = now.plus(joining.current().driverResponse());
		Instant latest = approach.pickupAt().minus(run.answerLead());
		return latest.isBefore(usual) ? latest : usual;
	}

	/** Not after the pickup, but never so soon that nobody could pay. */
	private Instant payBy(Trip trip, Instant now) {
		Instant usual = now.plus(properties.onlinePayments().hold());
		Instant soonest = now.plus(properties.onlinePayments().holdToJoin());
		Instant latest = trip.pickupAt().isBefore(soonest) ? soonest : trip.pickupAt();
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

	/** What somebody typed as a booking code, as it is stored; empty when it cannot be one. */
	static Optional<String> code(String typed) {
		String code = typed.replaceAll("[\\s-]", "").toUpperCase(Locale.ROOT);
		if (code.length() == CODE_LENGTH + 2 && code.startsWith("CR")) {
			code = code.substring(2);
		}
		return code.length() == CODE_LENGTH && code.chars().allMatch(letter -> CODE_ALPHABET.indexOf(letter) >= 0)
				? Optional.of("CR-" + code) : Optional.empty();
	}

	private static String newCode() {
		StringBuilder code = new StringBuilder("CR-");
		for (int i = 0; i < CODE_LENGTH; i++) {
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

	/** Where a booking comes from. @param repeatId the repeating booking that made it, or {@code null} */
	private record Origin(String source, UUID searchId, UUID repeatId) {
	}

	/** The ride is not what the passenger agreed to repeat. */
	static final class NotAgreed extends RuntimeException {

		private final PauseReason reason;

		NotAgreed(PauseReason reason) {
			super(reason.name());
			this.reason = reason;
		}

		PauseReason reason() {
			return reason;
		}

	}

}
