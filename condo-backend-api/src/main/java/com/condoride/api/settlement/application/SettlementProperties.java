package com.condoride.api.settlement.application;

import java.util.List;

import com.condoride.api.settlement.domain.CashLimits;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.validation.annotation.Validated;

/**
 * Cash commission ({@code condoride.settlement}).
 *
 * @param defaultLimits for drivers without limits of their own, until finance sets general ones
 * @param warningAtPercent of either limit
 * @param deposits adding to the prepaid balance online
 * @param payTo Condo Ride's own accounts; empty until they are known, and drivers are then told to get in touch
 */
@Validated
@ConfigurationProperties("condoride.settlement")
public record SettlementProperties(@NotNull @Valid DefaultLimits defaultLimits,
		@Min(1) @Max(100) int warningAtPercent, @NotNull @Valid Deposits deposits, List<@Valid PayTo> payTo) {

	public SettlementProperties {
		payTo = payTo == null ? List.of() : List.copyOf(payTo);
	}

	public record DefaultLimits(@Min(1) int maxRides, @Min(1) long maxAmountMinor) {

		CashLimits limits() {
			return new CashLimits(maxRides, maxAmountMinor);
		}

	}

	/**
	 * @param enabled off until counsel has cleared deposits (D-06)
	 * @param maxPrepaidMinor the most that a driver may have prepaid, after the deposit has paid what is owed
	 */
	public record Deposits(boolean enabled, @Min(1) long minAmountMinor, @Min(1) long maxPrepaidMinor) {
	}

	public record PayTo(@NotBlank String bankEn, @NotBlank String bankAm, @NotBlank String accountName,
			@NotBlank String accountNumber) {
	}

}
