package com.condoride.api.booking.application;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

import com.condoride.api.booking.application.BookingTypes.CashCollectionStatus;
import com.condoride.api.booking.application.BookingTypes.ParticipationType;
import com.condoride.api.booking.application.BookingTypes.PaymentMethod;
import com.condoride.api.platform.money.Money;
import com.condoride.api.ride.application.RideStatus;
import io.swagger.v3.oas.annotations.media.Schema;

/** What a driver sees of the bookings on their ride (API specification §2.5, §3.7, §3.8, §3.11). */
public final class DriverRunViews {

	private DriverRunViews() {
	}

	/** @param publicKey verifies QR payloads: the 32 bytes of an Ed25519 key, base64url without padding */
	@Schema(name = "RideManifest")
	public record Manifest(UUID rideId, RideStatus status, Instant generatedAt, String publicKey,
			List<ManifestStop> stops, List<ManifestPassenger> passengers) {
	}

	@Schema(name = "RideManifestStop")
	public record ManifestStop(int seq, UUID placeId, String nameEn, String nameAm, Instant plannedAt, boolean pickup,
			boolean dropoff) {
	}

	/**
	 * Never a last name, a phone number, a PIN or a QR payload.
	 *
	 * @param pinCheck lower-case hex SHA-256 of {@code <bookingId>:<pin>}, to check a PIN without a connection
	 */
	@Schema(name = "RideManifestPassenger")
	public record ManifestPassenger(UUID bookingId, String code,
			@Schema(types = { "string", "null" }) String firstName, int seats, BookingStatus status,
			ParticipationType participationType, int pickupSeq, int dropoffSeq, Money payable,
			PaymentMethod paymentMethod, CashCollectionStatus cashCollectionStatus, String pinCheck,
			@Schema(types = { "string", "null" }, format = "date-time") Instant boardedAt,
			@Schema(types = { "string", "null" }, format = "date-time") Instant droppedOffAt) {
	}

	@Schema(name = "RideEventResults")
	public record EventResults(List<EventResult> results) {
	}

	/**
	 * @param result DUPLICATE: applied before. A rejection is final and is repeated as REJECTED
	 * @param code only for REJECTED
	 * @param flagged applied, but operations will look at it; absent otherwise
	 */
	@Schema(name = "RideEventResult")
	public record EventResult(UUID eventId, EventOutcome result,
			@Schema(types = { "string", "null" }) RejectionCode code,
			@Schema(types = { "boolean", "null" }) Boolean flagged) {
	}

	public enum EventOutcome {

		APPLIED, DUPLICATE, REJECTED

	}

	/** VALIDATION_FAILED: a member that this type of event needs is missing. */
	public enum RejectionCode {

		VALIDATION_FAILED, NOT_FOUND, INVALID_STATE, TIMESTAMP_IMPLAUSIBLE, EVENT_ID_REUSED, CODE_INVALID,
		GRACE_NOT_OVER, CASH_AMOUNT_MISMATCH, CASH_NOT_RECORDED

	}

	/**
	 * @param passengers travellers who were carried, one per seat; {@code noShows} likewise
	 * @param earnings an estimate from the bookings; nothing is posted yet
	 */
	@Schema(name = "RideCompletion")
	public record Completion(UUID rideId, RideStatus status, Instant completedAt, int passengers, int noShows,
			Earnings earnings) {
	}

	/** Fares that were paid. Cash the driver did not get counts neither as a fare nor for the commission. */
	@Schema(name = "RideEarnings")
	public record Earnings(Money cashFares, Money digitalFares, Money commission, Money net) {
	}

	@Schema(name = "JoinRequests")
	public record JoinRequests(Instant serverTime, List<JoinRequest> items) {
	}

	/** Somebody who asks to join the ride on its way. */
	@Schema(name = "JoinRequest")
	public record JoinRequest(UUID bookingId, @Schema(types = { "string", "null" }) String firstName, int seats,
			JoinStop pickup, JoinStop dropoff, Money payable, PaymentMethod paymentMethod, int stopsAway,
			Instant estimatedPickupAt, Instant expiresAt) {
	}

	@Schema(name = "JoinRequestStop")
	public record JoinStop(int seq, UUID placeId, String nameEn, String nameAm) {
	}

	/** @param status CONFIRMED or REJECTED */
	@Schema(name = "JoinDecision")
	public record JoinDecision(UUID bookingId, BookingStatus status) {
	}

}
