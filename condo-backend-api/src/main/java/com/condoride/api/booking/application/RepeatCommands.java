package com.condoride.api.booking.application;

import java.time.LocalDate;
import java.util.UUID;

import com.condoride.api.booking.application.BookingTypes.PaymentMethod;
import com.condoride.api.booking.application.RepeatTypes.RepeatStatus;
import com.condoride.api.platform.money.Money;
import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import tools.jackson.databind.JsonNode;

/** The requests of {@code /v1/recurring-seat-bookings} (API specification §3.14). */
public final class RepeatCommands {

	private static final String HH_MM = "^([01][0-9]|2[0-3]):[0-5][0-9]$";

	private static final String DAYS = "Bit 0 = Monday … bit 6 = Sunday: 31 is Monday to Friday";

	private RepeatCommands() {
	}

	@Schema(name = "RecurringSeatBookingPreviewRequest")
	public record PreviewRequest(@NotNull UUID rideId, @NotNull UUID pickupPlaceId, @NotNull UUID dropoffPlaceId,
			@NotNull @Min(1) @Max(60) Integer seats,
			@Schema(types = { "integer", "null" },
					description = DAYS + ". Default: every day of the schedule") @Min(1) @Max(127) Integer daysOfWeek) {
	}

	/** @param agreedPayable the highest price of one day, for all seats */
	@Schema(name = "NewRecurringSeatBooking")
	public record NewRepeat(@NotNull UUID scheduleId, @NotNull UUID pickupPlaceId, @NotNull UUID dropoffPlaceId,
			@NotNull @Min(1) @Max(60) Integer seats, @Schema(description = DAYS) @NotNull @Min(1) @Max(127) Integer daysOfWeek,
			@Schema(types = { "string", "null" }, format = "date", description = "Last day, inclusive") LocalDate validUntil,
			@Schema(description = "Only CASH for now") @NotNull PaymentMethod paymentMethod,
			@Schema(description = "HH:mm in Addis Ababa") @NotNull @Pattern(regexp = HH_MM,
					message = "must be HH:mm") String agreedDepartureTime,
			@NotNull Money agreedPayable) {
	}

	/**
	 * Absent members keep their value.
	 *
	 * @param validUntil a tree, because {@code null} removes the end and absent keeps it
	 */
	@Schema(name = "RecurringSeatBookingPatch")
	public record RepeatPatch(@Schema(types = { "string", "null" }) RepeatStatus status,
			@Schema(types = { "integer", "null" }, description = DAYS) @Min(1) @Max(127) Integer daysOfWeek,
			@Schema(implementation = String.class, types = { "string", "null" }, format = "date",
					description = "Last day, inclusive; null removes the end") JsonNode validUntil,
			@Schema(types = { "string", "null" }, description = "HH:mm in Addis Ababa") @Pattern(regexp = HH_MM,
					message = "must be HH:mm") String agreedDepartureTime,
			@Schema(nullable = true) Money agreedPayable) {
	}

}
