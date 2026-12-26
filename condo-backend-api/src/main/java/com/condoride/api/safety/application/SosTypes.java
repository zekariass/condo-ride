package com.condoride.api.safety.application;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

import com.condoride.api.geo.application.LatLng;
import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.Valid;
import jakarta.validation.constraints.DecimalMax;
import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.NotNull;

/** Calling for help during a ride (API specification §2.6). */
public final class SosTypes {

	private SosTypes() {
	}

	@Schema(name = "IncidentStatus")
	public enum Status {

		OPEN, IN_PROGRESS, CLOSED

	}

	@Schema(name = "PhonePosition")
	public record PhonePosition(@NotNull @DecimalMin("-90") @DecimalMax("90") Double lat,
			@NotNull @DecimalMin("-180") @DecimalMax("180") Double lng,
			@Schema(types = { "number", "null" }, description = "Metres") @DecimalMin("0") @DecimalMax("100000") Double accuracyM) {

		LatLng point() {
			return new LatLng(lat, lng);
		}

	}

	/** @param location left out when the phone does not know it: the call must not wait for it */
	@Schema(name = "NewSos")
	public record NewSos(@NotNull UUID rideId, @Schema(nullable = true) @Valid PhonePosition location) {
	}

	/**
	 * @param seenAt when somebody at the safety desk took it
	 * @param closed the safety desk has closed it: the phone stops sending its position
	 * @param contacts who is told by SMS, in the order the user chose them
	 */
	@Schema(name = "Sos")
	public record Sos(UUID id, UUID rideId, Instant raisedAt,
			@Schema(types = { "string", "null" }, format = "date-time") Instant seenAt,
			@Schema(types = { "string", "null" }, format = "date-time") Instant safeAt, boolean closed,
			List<ToldContact> contacts) {
	}

	@Schema(name = "ToldContact")
	public record ToldContact(String name, TextStatus status) {
	}

	/** PENDING is on its way or tried again; SENT was accepted by the SMS provider, which is not yet read. */
	@Schema(name = "SosTextStatus")
	public enum TextStatus {

		PENDING, SENT, FAILED

	}

	@Schema(name = "OpenSos")
	public record OpenSos(@Schema(nullable = true) Sos sos) {
	}

}
