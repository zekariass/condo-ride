package com.condoride.api.booking.application;

import java.time.Duration;

import com.condoride.api.platform.ratelimit.RateLimiter.Limit;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotNull;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.validation.annotation.Validated;

/**
 * Booking settings ({@code condoride.booking}).
 *
 * @param cancellationPolicy the usual policy for new bookings, as the terms of use promise it; staff can make it kinder in
 * the console ({@link CancellationTerms}), and each booking keeps its own copy
 * @param cancellationPreviewTtl how long a passenger may take to agree to a cancellation preview
 * @param quotesPerPassenger fare quotes per passenger; every booking needs a new one, so this limits bookings too
 * @param boardingSigningKey base64 of the 32-byte Ed25519 private key that signs boarding QR codes, or blank
 * ({@link BoardingCodes})
 * @param boardingCodeGrace boarding QR codes stay valid this long after the ride's planned arrival
 * @param ratingWindow how long after getting off a passenger may rate the driver
 * @param onlinePayments how long a seat is held for somebody who pays online
 */
@Validated
@ConfigurationProperties("condoride.booking")
public record BookingProperties(@NotNull @Valid CancellationPolicy cancellationPolicy, @NotNull Duration cancellationPreviewTtl,
		@NotNull Limit quotesPerPassenger, String boardingSigningKey, @NotNull Duration boardingCodeGrace,
		@NotNull Duration ratingWindow, @NotNull @Valid OnlinePayments onlinePayments) {

	/** Never prints the key. */
	@Override
	public String toString() {
		return "BookingProperties[cancellationPolicy=" + cancellationPolicy + "]";
	}

	/**
	 * @param hold for a ride that has not started
	 * @param holdToJoin after the driver has accepted somebody on the way
	 * @param grace the seat is given up this much later, because the provider may still be confirming the payment
	 */
	public record OnlinePayments(@NotNull Duration hold, @NotNull Duration holdToJoin, @NotNull Duration grace) {
	}

	/**
	 * Passenger cancellations (product requirements §13.7). Change {@code version} together with any value.
	 *
	 * @param freeUntilMinutes free until this long before departure
	 * @param feePercent of what the passenger paid, afterwards; digital payments only
	 */
	public record CancellationPolicy(@Min(1) int version, @Min(0) int freeUntilMinutes,
			@Min(0) @Max(100) int feePercent) {
	}

}
