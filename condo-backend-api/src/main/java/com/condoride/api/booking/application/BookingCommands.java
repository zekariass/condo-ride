package com.condoride.api.booking.application;

import java.util.UUID;

import com.condoride.api.booking.application.BookingTypes.PaymentMethod;
import com.condoride.api.booking.application.BookingTypes.Source;
import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

/** Request bodies of the booking endpoints (API specification §2.4, §3.5). */
public final class BookingCommands {

	private BookingCommands() {
	}

	@Schema(name = "NewFareQuote")
	public record NewQuote(@NotNull UUID rideId, @NotNull UUID pickupPlaceId, @NotNull UUID dropoffPlaceId,
			@NotNull @Min(1) @Max(100) Integer seats) {
	}

	/** Ride, section, seats and fare are the quote's, so a client cannot ask for anything else than it was shown. */
	@Schema(name = "NewBooking")
	public record NewBooking(@NotNull UUID fareQuoteId,
			@Schema(description = "Only CASH for now") @NotNull PaymentMethod paymentMethod, @NotNull Source source,
			@Schema(types = { "string", "null" }, format = "uuid") UUID searchId) {
	}

	/** @param walkMinutes to the pickup; {@code null} for no reminder */
	@Schema(name = "LeaveReminder")
	public record LeaveReminder(
			@Schema(types = { "integer", "null" }, format = "int32") @Min(0) @Max(60) Integer walkMinutes) {
	}

	/** @param previewToken from the cancellation preview the passenger agreed to */
	@Schema(name = "BookingCancellation")
	public record Cancellation(@NotBlank @Size(max = 200) String previewToken,
			@Schema(types = { "string", "null" }) @Size(max = 300) String reason) {
	}

}
