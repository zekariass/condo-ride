package com.condoride.api.booking.application;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

import com.condoride.api.booking.application.BookingTypes.CancelledBy;
import com.condoride.api.booking.application.BookingTypes.CashCollectionStatus;
import com.condoride.api.booking.application.BookingTypes.ParticipationType;
import com.condoride.api.booking.application.BookingTypes.PaymentMethod;
import com.condoride.api.booking.application.BookingTypes.PaymentStatus;
import com.condoride.api.geo.application.LatLng;
import com.condoride.api.platform.money.Money;
import com.condoride.api.ride.application.RideStatus;
import com.condoride.api.ride.application.RideViews.RideRoute;
import io.swagger.v3.oas.annotations.media.Schema;

/** What a passenger sees of quotes and bookings (API specification §2.4, §3.5). */
public final class BookingViews {

	private BookingViews() {
	}

	/** @param lines the breakdown per seat, adding up to {@code farePerSeat} */
	@Schema(name = "FareQuote")
	public record FareQuote(UUID quoteId, Instant expiresAt, Money farePerSeat, List<FareQuoteLine> lines, Money total,
			Money platformDiscount, Money tax, Money payable) {
	}

	/** @param code FIXED_FARE, BASE, DISTANCE, TIME, MINIMUM_FARE, MAXIMUM_FARE, DIRECTIONAL or ROUNDING */
	@Schema(name = "FareQuoteLine")
	public record FareQuoteLine(String code, Money amount) {
	}

	/**
	 * @param boarding only while CONFIRMED
	 * @param cancellable whether the passenger can cancel now
	 * @param cancelReason the passenger's words, or DRIVER_CANCELLED / RIDE_CANCELLED when the ride was cancelled
	 */
	@Schema(name = "Booking")
	public record Booking(UUID id, String code, BookingStatus status, BookingRide ride, BookingStop pickup,
			BookingStop dropoff, int seats, BookingFare fare, PaymentMethod paymentMethod, PaymentStatus paymentStatus,
			CashCollectionStatus cashCollectionStatus, ParticipationType participationType,
			@Schema(nullable = true) Boarding boarding, boolean cancellable, Instant createdAt,
			@Schema(types = { "string", "null" }, format = "date-time") Instant cancelledAt,
			@Schema(types = { "string", "null" }) CancelledBy cancelledBy,
			@Schema(types = { "string", "null" }) String cancelReason) {
	}

	@Schema(name = "BookingRide")
	public record BookingRide(UUID id, RideStatus status, RideRoute route, Instant departureAt, BookingVehicle vehicle,
			BookingDriver driver) {
	}

	/** @param plate in full: the passenger has to find the car */
	@Schema(name = "BookingVehicle")
	public record BookingVehicle(String categoryCode, String make, String model, String colourEn,
			@Schema(types = { "string", "null" }) String colourAm, String plate) {
	}

	@Schema(name = "BookingDriver")
	public record BookingDriver(String firstName) {
	}

	/** @param at planned time at this stop */
	@Schema(name = "BookingStop")
	public record BookingStop(int seq, UUID placeId, String nameEn, String nameAm, LatLng location,
			@Schema(types = { "string", "null" }) String instructionsEn,
			@Schema(types = { "string", "null" }) String instructionsAm, Instant at) {
	}

	@Schema(name = "BookingFare")
	public record BookingFare(Money farePerSeat, Money total, Money platformDiscount, Money tax, Money payable) {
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
