package com.condoride.api.passenger.application;

import java.util.UUID;

import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;

/** The requests of {@code /v1/me/saved-routes} (API specification §3.4). */
public final class SavedRouteCommands {

	static final String HH_MM = "^([01][0-9]|2[0-3]):[0-5][0-9]$";

	private static final String DAYS = "Bit 0 = Monday … bit 6 = Sunday: 31 is Monday to Friday";

	private SavedRouteCommands() {
	}

	@Schema(name = "NewSavedRoute")
	public record NewSavedRoute(@NotNull UUID originPlaceId, @NotNull UUID destinationPlaceId,
			@Schema(description = DAYS) @NotNull @Min(1) @Max(127) Integer daysOfWeek,
			@Schema(description = "HH:mm in Addis Ababa") @NotNull @Pattern(regexp = HH_MM,
					message = "must be HH:mm") String windowStart,
			@Schema(description = "HH:mm in Addis Ababa, after the start") @NotNull @Pattern(regexp = HH_MM,
					message = "must be HH:mm") String windowEnd,
			@Schema(types = { "integer", "null" }, description = "Default 1") @Min(1) @Max(60) Integer seats,
			@Schema(types = { "integer", "null" }, description = "Default 500") @Min(0) @Max(2000) Integer maxWalkMeters,
			@Schema(types = { "boolean", "null" }, description = "Default true") Boolean alertsEnabled) {
	}

	/** Absent members keep their value. */
	@Schema(name = "SavedRoutePatch")
	public record SavedRoutePatch(@Schema(types = { "string", "null" }, format = "uuid") UUID originPlaceId,
			@Schema(types = { "string", "null" }, format = "uuid") UUID destinationPlaceId,
			@Schema(types = { "integer", "null" }, description = DAYS) @Min(1) @Max(127) Integer daysOfWeek,
			@Schema(types = { "string", "null" }) @Pattern(regexp = HH_MM, message = "must be HH:mm") String windowStart,
			@Schema(types = { "string", "null" }) @Pattern(regexp = HH_MM, message = "must be HH:mm") String windowEnd,
			@Schema(types = { "integer", "null" }) @Min(1) @Max(60) Integer seats,
			@Schema(types = { "integer", "null" }) @Min(0) @Max(2000) Integer maxWalkMeters,
			@Schema(types = { "boolean", "null" }) Boolean alertsEnabled) {
	}

}
