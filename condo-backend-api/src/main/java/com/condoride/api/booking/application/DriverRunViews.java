package com.condoride.api.booking.application;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

import com.condoride.api.booking.application.BookingCommands.BlockPickup;
import com.condoride.api.booking.application.BookingTypes.CashCollectionStatus;
import com.condoride.api.booking.application.BookingTypes.ParticipationType;
import com.condoride.api.booking.application.BookingTypes.PaymentMethod;
import com.condoride.api.booking.application.RideSettlement.CashStanding;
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
	 * @param pickupAt planned, at the block or at the stop
	 * @param blockPickup where to collect this passenger; absent for the stop, and once the passenger has got off
	 * @param pickupSurcharge part of {@code payable}, without commission
	 * @param pinCheck lower-case hex SHA-256 of {@code <bookingId>:<pin>}, to check a PIN without a connection
	 */
	@Schema(name = "RideManifestPassenger")
	public record ManifestPassenger(UUID bookingId, String code,
			@Schema(types = { "string", "null" }) String firstName, int seats, BookingStatus status,
			ParticipationType participationType, int pickupSeq, int dropoffSeq, Instant pickupAt,
			@Schema(nullable = true) BlockPickup blockPickup, Money pickupSurcharge, Money payable,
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
	 * @param commissionStatus what the driver owes for cash rides, this one included
	 */
	@Schema(name = "RideCompletion")
	public record Completion(UUID rideId, RideStatus status, Instant completedAt, int passengers, int noShows,
			Earnings earnings, CommissionStatus commissionStatus) {
	}

	/**
	 * Fares that were paid, online also of those who did not come, and what was kept of late cancellations. Cash the driver
	 * did not get counts neither as a fare nor for the commission.
	 *
	 * @param pickupSurcharges paid on top of the fares for pickups from a block, without commission
	 */
	@Schema(name = "RideEarnings")
	public record Earnings(Money cashFares, Money digitalFares, Money pickupSurcharges, Money commission, Money net) {
	}

	/**
	 * @param waived commission that a free journey took off; {@code commission} of the earnings is without it
	 * @param owedForThisRide after what the prepaid balance paid at once
	 */
	@Schema(name = "RideCommissionStatus")
	public record CommissionStatus(Money waived, Money owedForThisRide, Money paidFromEarnings, Money paidFromPrepaid,
			Money totalOwed,
			CashEligibilityView cashEligibility) {
	}

	/**
	 * @param eligible whether passengers can book with cash
	 * @param warning a limit is near or reached
	 * @param overrideUntil cash is allowed until then whatever is owed; absent without such an exception
	 * @param reason the limit that was reached; present exactly when {@code eligible} is false
	 */
	@Schema(name = "CashEligibility")
	public record CashEligibilityView(boolean eligible, boolean warning, int unsettledRides, int maxRides,
			Money outstanding, Money maxOutstanding, int warningAtPercent,
			@Schema(types = { "string", "null" }, format = "date-time") Instant overrideUntil,
			@Schema(types = { "string", "null" }) CashRestriction reason) {

		public static CashEligibilityView of(CashStanding standing) {
			return new CashEligibilityView(standing.eligible(), standing.warning(), standing.unsettledRides(),
					standing.maxRides(), standing.outstanding(), standing.maxOutstanding(), standing.warningAtPercent(),
					standing.overrideUntil(),
					standing.reason() == null ? null : CashRestriction.valueOf(standing.reason()));
		}

	}

	public enum CashRestriction {

		MAX_RIDES, MAX_AMOUNT, BOTH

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

	/**
	 * @param allowed {@code false}: no ride offers it at the moment
	 * @param surcharge once per booking, all of it for the driver
	 * @param maxDistanceMetres from a stop, as the crow flies
	 * @param minutesBefore the stop's time the driver comes to the block
	 */
	public record BlockPickupTerms(boolean allowed, Money surcharge, int maxDistanceMetres, int minutesBefore,
			int maxPerRide) {
	}

}
