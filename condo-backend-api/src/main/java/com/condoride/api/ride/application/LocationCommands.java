package com.condoride.api.ride.application;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.Valid;
import jakarta.validation.constraints.DecimalMax;
import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

/** Where a driver's phone says the vehicle was (API specification §2.5). */
public final class LocationCommands {

	private LocationCommands() {
	}

	@Schema(name = "LocationBatch")
	public record LocationBatch(@NotNull UUID rideId, @NotNull @Size(min = 1, max = 50) List<@NotNull @Valid LocationPoint> points) {
	}

	@Schema(name = "LocationPoint")
	public record LocationPoint(@NotNull @DecimalMin("-90") @DecimalMax("90") Double lat,
			@NotNull @DecimalMin("-180") @DecimalMax("180") Double lng, @NotNull Instant recordedAt,
			@Schema(types = { "number", "null" }) @DecimalMin("0") @DecimalMax("360") Double headingDeg,
			@Schema(types = { "number", "null" }) @Min(0) @Max(1000) Double speedMps,
			@Schema(types = { "number", "null" }, description = "Radius of the likely error in metres") @Min(0) Double accuracyM) {
	}

}
