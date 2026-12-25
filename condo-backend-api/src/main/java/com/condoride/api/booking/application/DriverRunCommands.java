package com.condoride.api.booking.application;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

import com.condoride.api.booking.application.BookingTypes.BoardingMethod;
import com.condoride.api.geo.application.LatLng;
import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

/** What a driver sends while running a ride (API specification §3.7, §3.8, §3.11). */
public final class DriverRunCommands {

	private DriverRunCommands() {
	}

	public enum RideEventType {

		ARRIVED_AT_STOP, DEPARTED_STOP, BOARDED, NO_SHOW, CASH_COLLECTED, CASH_NOT_COLLECTED, DROPPED_OFF

	}

	@Schema(name = "RideEventBatch")
	public record RideEventBatch(@NotNull @Size(min = 1, max = 50) List<@NotNull @Valid RideEvent> events) {
	}

	/**
	 * Something that happened on the ride. Which of the later members it needs depends on its type.
	 *
	 * @param eventId chosen by the phone; the same event may be sent again and is applied once
	 * @param code the PIN or QR payload the driver took. Checked and forgotten: never stored, logged or sent back
	 */
	@Schema(name = "RideEvent")
	public record RideEvent(@NotNull UUID eventId, @NotNull RideEventType type, @NotNull Instant deviceRecordedAt,
			@Schema(types = { "boolean", "null" }) Boolean offline, @Schema(nullable = true) @Valid LatLng location,
			@Schema(types = { "integer", "null" }, format = "int32") Integer stopSeq,
			@Schema(types = { "string", "null" }, format = "uuid") UUID bookingId,
			@Schema(types = { "string", "null" }) BoardingMethod method,
			@Schema(types = { "string", "null" }) @Size(max = 600) String code,
			@Schema(types = { "integer", "null" }, format = "int64") Long amountMinor) {

		/** Without the code and the position. */
		@Override
		public String toString() {
			return "RideEvent[" + type + " " + eventId + "]";
		}

	}

	@Schema(name = "RideCompletionRequest")
	public record CompletionRequest(
			@Schema(types = { "string", "null" }, format = "date-time") Instant deviceRecordedAt) {
	}

	@Schema(name = "JoinRequestRejection")
	public record Rejection(@Schema(types = { "string", "null" }) @Size(max = 300) String reason) {
	}

}
