package com.condoride.api.booking.application;

import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

import com.condoride.api.booking.application.BookingCommands.BlockPickup;
import com.condoride.api.booking.application.BookingTypes.CancelledBy;
import com.condoride.api.booking.application.BookingTypes.CashCollectionStatus;
import com.condoride.api.booking.application.BookingTypes.ParticipationType;
import com.condoride.api.booking.application.BookingTypes.PaymentMethod;
import com.condoride.api.booking.application.BookingTypes.PaymentStatus;
import com.condoride.api.geo.application.LatLng;
import com.condoride.api.platform.money.Money;
import com.condoride.api.ride.application.RideRuns.Progress;
import com.condoride.api.ride.application.RideStatus;
import com.condoride.api.ride.application.RideViews.RideRoute;
import io.swagger.v3.oas.annotations.media.Schema;

/** What a passenger sees of quotes and bookings (API specification §2.4, §3.5). */
public final class BookingViews {

	private BookingViews() {
	}

	/**
	 * @param lines the breakdown per seat, adding up to {@code farePerSeat}
	 * @param pickupSurcharge once per booking, for a pickup from the block
	 * @param pickupAt planned, at the block or at the stop
	 */
	@Schema(name = "FareQuote")
	public record FareQuote(UUID quoteId, Instant expiresAt, Money farePerSeat, List<FareQuoteLine> lines, Money total,
			Money platformDiscount, Money tax, Money pickupSurcharge, Money payable, Instant pickupAt) {
	}

	/** @param code FIXED_FARE, BASE, DISTANCE, TIME, MINIMUM_FARE, MAXIMUM_FARE, DIRECTIONAL or ROUNDING */
	@Schema(name = "FareQuoteLine")
	public record FareQuoteLine(String code, Money amount) {
	}

	/**
	 * @param boarding only while CONFIRMED
	 * @param cancellable whether the passenger can cancel now
	 * @param cancelReason the passenger's words, or DRIVER_CANCELLED / RIDE_CANCELLED / RIDE_NOT_OPERATED
	 * @param driverResponseExpiresAt only while PENDING_DRIVER_APPROVAL
	 * @param holdExpiresAt only while HELD: until then it has to be paid online
	 * @param refund what goes back of online payments for this booking, also of one that came too late
	 * @param enRoute only for EN_ROUTE, while the passenger waits for the vehicle
	 * @param rating what the passenger gave the driver
	 * @param canRate completed, not rated yet, and still in time
	 * @param repeatable the ride belongs to an active schedule the passenger does not repeat yet
	 * @param recurringBookingId the repeating booking that made this one
	 * @param walkMinutes to the pickup, for the reminder to leave; {@code null} without one
	 * @param blockPickup where the driver collects the passenger instead of at the stop; {@code pickup.at} is then the
	 * time there
	 */
	@Schema(name = "Booking")
	public record Booking(UUID id, String code, BookingStatus status, BookingRide ride, BookingStop pickup,
			BookingStop dropoff, int seats, BookingFare fare, PaymentMethod paymentMethod, PaymentStatus paymentStatus,
			CashCollectionStatus cashCollectionStatus, ParticipationType participationType,
			@Schema(nullable = true) Boarding boarding, boolean cancellable, Instant createdAt,
			@Schema(types = { "string", "null" }, format = "date-time") Instant cancelledAt,
			@Schema(types = { "string", "null" }) CancelledBy cancelledBy,
			@Schema(types = { "string", "null" }) String cancelReason,
			@Schema(types = { "string", "null" }, format = "date-time") Instant boardedAt,
			@Schema(types = { "string", "null" }, format = "date-time") Instant droppedOffAt,
			@Schema(types = { "string", "null" }, format = "date-time") Instant driverResponseExpiresAt,
			@Schema(types = { "string", "null" }, format = "date-time") Instant holdExpiresAt,
			@Schema(nullable = true) BookingRefund refund, @Schema(nullable = true) EnRoute enRoute, @Schema(nullable = true) GivenRating rating, boolean canRate,
			boolean repeatable,
			@Schema(types = { "string", "null" }, format = "uuid") UUID recurringBookingId,
			@Schema(types = { "integer", "null" }, format = "int32", minimum = "0", maximum = "60") Integer walkMinutes,
			@Schema(nullable = true) BlockPickup blockPickup) {
	}

	/**
	 * The vehicle on its way to the pickup.
	 *
	 * @param waitingTimeMinutes from now, rounded down, so that nobody comes too late
	 * @param stopsAway stops the vehicle still has to reach, the pickup included; 0 when it is there
	 */
	@Schema(name = "BookingEnRoute")
	public record EnRoute(Instant estimatedPickupAt, int waitingTimeMinutes, int stopsAway) {

		static EnRoute of(Progress progress, int pickupSeq, Instant pickupAt, Instant now) {
			return new EnRoute(pickupAt, (int) Math.max(0, Duration.between(now, pickupAt).toMinutes()),
					Approach.stopsAway(progress, pickupSeq));
		}

	}

	/** @param sent the money is on its way; before, somebody still has to send it */
	@Schema(name = "BookingRefund")
	public record BookingRefund(Money amount, boolean sent) {
	}

	@Schema(name = "GivenRating")
	public record GivenRating(@Schema(minimum = "1", maximum = "5") int stars) {
	}

	@Schema(name = "BookingRide")
	public record BookingRide(UUID id, RideStatus status, RideRoute route, Instant departureAt, BookingVehicle vehicle,
			BookingDriver driver) {
	}

	/** @param plate in full, because the passenger has to find the car; only once the booking has been confirmed */
	@Schema(name = "BookingVehicle")
	public record BookingVehicle(String categoryCode, String make, String model, String colourEn,
			@Schema(types = { "string", "null" }) String colourAm,
			@Schema(types = { "string", "null" }) String plate) {

		BookingVehicle withoutPlate() {
			return new BookingVehicle(categoryCode, make, model, colourEn, colourAm, null);
		}

	}

	@Schema(name = "BookingDriver")
	public record BookingDriver(String firstName,
			@Schema(types = { "string", "null" }, format = "uuid", description = "Of GET /v1/driver-photos/{photoId}; absent without a photo") UUID photoId) {
	}

	/** @param at planned time at this stop; for EN_ROUTE the estimate when the passenger asked */
	@Schema(name = "BookingStop")
	public record BookingStop(int seq, UUID placeId, String nameEn, String nameAm, LatLng location,
			@Schema(types = { "string", "null" }) String instructionsEn,
			@Schema(types = { "string", "null" }) String instructionsAm, Instant at) {
	}

	@Schema(name = "BookingFare")
	public record BookingFare(Money farePerSeat, Money total, Money platformDiscount, Money tax, Money pickupSurcharge,
			Money payable) {
	}

	/** What the passenger shows when boarding. Never logged: {@link #toString()} hides both. */
	@Schema(name = "BoardingCode")
	public record Boarding(String pin, String qrPayload) {

		@Override
		public String toString() {
			return "Boarding[REDACTED]";
		}

	}

	/**
	 * What cancelling now would mean.
	 *
	 * @param freeUntil until when cancelling is free and does not count; absent once that has passed
	 * @param countsAgainstPassenger a late cancellation, which replaces a fee for cash passengers
	 */
	@Schema(name = "CancellationPreview")
	public record CancellationPreview(String previewToken, Instant expiresAt, Money fee, Money refund,
			@Schema(types = { "string", "null" }, format = "date-time") Instant freeUntil,
			boolean countsAgainstPassenger) {
	}

}
