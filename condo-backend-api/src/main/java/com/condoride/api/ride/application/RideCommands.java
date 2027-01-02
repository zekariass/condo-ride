package com.condoride.api.ride.application;

import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.UUID;

import com.condoride.api.platform.money.Money;
import com.condoride.api.ride.application.RideTypes.DepartureCommitment;
import com.condoride.api.ride.application.RideTypes.PaymentMethod;
import com.condoride.api.ride.application.RideTypes.ScheduleStatus;
import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;

/** Request bodies of the driver's ride endpoints (API specification §2.5, §3.10). */
public final class RideCommands {

	static final String HH_MM = "^([01]\\d|2[0-3]):[0-5]\\d$";

	private RideCommands() {
	}

	/** A journey to estimate. Without {@code serviceLocations}: every route location with the route's permissions. */
	@Schema(name = "RideDraft")
	public record RideDraft(@NotNull UUID vehicleId, @NotNull UUID routeVersionId, @NotNull Instant departureAt,
			@NotNull @Min(1) @Max(100) Integer seatsOffered,
			@Schema(types = { "array", "null" }) @Size(max = 100) List<@NotNull @Valid ServiceLocation> serviceLocations) {
	}

	/** {@link RideDraft} plus how it is offered. */
	@Schema(name = "NewRide")
	public record NewRide(@NotNull UUID vehicleId, @NotNull UUID routeVersionId, @NotNull Instant departureAt,
			@NotNull @Min(1) @Max(100) Integer seatsOffered,
			@Schema(types = { "array", "null" }) @Size(max = 100) List<@NotNull @Valid ServiceLocation> serviceLocations,
			@Schema(description = "CASH when the driver takes it, which counts while the platform allows cash; online payment (GATEWAY) is always possible while the platform has it on") @NotEmpty List<@NotNull PaymentMethod> paymentMethods,
			@Schema(types = { "boolean", "null" }, description = "Passengers may ask to join on the way; default true") Boolean enRouteBookingEnabled,
			@Schema(types = { "boolean", "null" }, description = "Passengers may ask to be collected at their block; default false") Boolean blockPickupEnabled,
			@Schema(types = { "string", "null" }, description = "Default GUARANTEED") DepartureCommitment departureCommitment,
			@Schema(types = { "integer", "null" }) @Min(1) Integer minimumPassengers,
			@Schema(nullable = true) Money minimumJourneyRevenue,
			@Schema(types = { "string", "null" }, format = "date-time",
					description = "CONDITIONAL only; default 30 minutes before departure") Instant conditionalDeadlineAt,
			@Schema(types = { "integer", "null" }, description = "Default 10") @Min(0) Integer bookingCutoffMinutes) {
	}

	/** Absent flags count as false. */
	@Schema(name = "RideServiceLocation")
	public record ServiceLocation(@NotNull UUID placeId, @Schema(types = { "boolean", "null" }) Boolean pickup,
			@Schema(types = { "boolean", "null" }) Boolean dropoff,
			@Schema(types = { "boolean", "null" }) Boolean initialCollection) {
	}

	@Schema(name = "RideCancellation")
	public record Cancellation(@NotNull @Pattern(regexp = "(?s).*\\S.*", message = "must not be blank") @Size(
			max = 500) String reason) {
	}

	/** @param deviceRecordedAt when the driver pressed the button, if that was earlier (no connection) */
	@Schema(name = "RideStart")
	public record Start(@Schema(types = { "string", "null" }, format = "date-time") Instant deviceRecordedAt) {
	}

	@Schema(name = "NewRecurringSchedule")
	public record NewSchedule(@NotNull UUID vehicleId, @NotNull UUID routeVersionId,
			@Schema(description = "ISO weekdays, Monday = 1") @NotEmpty @Size(
					max = 7) List<@NotNull @Min(1) @Max(7) Integer> daysOfWeek,
			@Schema(description = "HH:mm in Addis Ababa") @NotNull @Pattern(regexp = HH_MM,
					message = "must be HH:mm") String departureTime,
			@NotNull @Min(1) @Max(100) Integer seatsOffered,
			@Schema(types = { "array", "null" }) @Size(max = 100) List<@NotNull @Valid ServiceLocation> serviceLocations,
			@Schema(description = "CASH when the driver takes it, which counts while the platform allows cash; online payment (GATEWAY) is always possible while the platform has it on") @NotEmpty List<@NotNull PaymentMethod> paymentMethods,
			@Schema(types = { "boolean", "null" }) Boolean enRouteBookingEnabled,
			@Schema(types = { "boolean", "null" }, description = "Passengers may ask to be collected at their block; default false") Boolean blockPickupEnabled,
			@Schema(types = { "integer", "null" }) @Min(0) Integer bookingCutoffMinutes,
			@Schema(types = { "string", "null" }, format = "date", description = "Default today") LocalDate validFrom,
			@Schema(types = { "string", "null" }, format = "date", description = "Last day, inclusive") LocalDate validUntil,
			@Schema(nullable = true) @Valid ReturnTrip returnTrip) {
	}

	/** Same days, vehicle, seats and payment as the outbound; it uses every location of its own route. */
	@Schema(name = "RecurringReturnTrip")
	public record ReturnTrip(@NotNull UUID routeVersionId,
			@NotNull @Pattern(regexp = HH_MM, message = "must be HH:mm") String departureTime) {
	}

	/** Absent members keep their value. */
	@Schema(name = "RecurringSchedulePatch")
	public record SchedulePatch(
			@Schema(types = { "array", "null" }) @Size(min = 1, max = 7) List<@NotNull @Min(1) @Max(7) Integer> daysOfWeek,
			@Schema(types = { "string", "null" }) @Pattern(regexp = HH_MM, message = "must be HH:mm") String departureTime,
			@Schema(types = { "integer", "null" }) @Min(1) @Max(100) Integer seatsOffered,
			@Schema(types = { "string", "null" }, format = "date") LocalDate validUntil,
			@Schema(types = { "string", "null" }) ScheduleStatus status) {
	}

}
