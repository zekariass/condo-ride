package com.condoride.api.payment.application;

import java.net.URI;
import java.time.Duration;
import java.util.Map;

import com.condoride.api.payment.application.PaymentCodes.Method;
import com.condoride.api.payment.application.PaymentCodes.Provider;
import com.condoride.api.platform.money.Money;
import com.condoride.api.platform.ratelimit.RateLimiter.Limit;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotNull;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.validation.annotation.Validated;

/**
 * Online payments ({@code condoride.payments}).
 *
 * @param methods who collects with each method, and how much at once
 * @param returnUrl where the provider's page leads afterwards; it says nothing about the payment
 * @param checkoutValidFor how long somebody has to pay
 * @param firstCheckAfter without a webhook; then the pauses grow to half the age of the payment
 * @param longestPause between two checks
 * @param checkUntil so long after the start the provider is asked, whatever it says
 * @param nudgeEvery an app that waits makes the next check come sooner, at most this often
 * @param lease how long one instance may take for one check
 * @param checkAtOnce {@code false}: only the job asks the provider
 */
@Validated
@ConfigurationProperties("condoride.payments")
public record PaymentsProperties(@NotNull Map<Method, @Valid Route> methods, @NotNull URI returnUrl,
		@NotNull Duration checkoutValidFor, @NotNull Duration firstCheckAfter, @NotNull Duration longestPause,
		@NotNull Duration checkUntil, @NotNull Duration nudgeEvery, @NotNull Duration lease, boolean checkAtOnce,
		@NotNull Limit startsPerUser, @NotNull Limit webhooksPerAddress) {

	public record Route(@NotNull Provider provider, @Min(1) long minMinor, @Min(1) long maxMinor) {

		boolean allows(Money amount) {
			return amount.amountMinor() >= minMinor && amount.amountMinor() <= maxMinor;
		}

	}

}
