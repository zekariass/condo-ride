package com.condoride.api.pricing.application;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

import com.condoride.api.platform.money.Money;
import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

/** Request bodies of the admin pricing endpoints (API specification §2.9.5). Amounts are checked in {@link Amounts}. */
public final class PricingCommands {

	static final long DEFAULT_ROUNDING_STEP = 100;

	private static final String EFFECTIVE_FROM = "Absent, or already past at approval: from the moment of approval";

	private PricingCommands() {
	}

	@Schema(name = "FareTableInput")
	public record FareTableInput(@NotNull UUID routeId, @NotBlank @Size(max = 32) String categoryCode,
			@Schema(types = { "string", "null" }, description = EFFECTIVE_FROM) Instant effectiveFrom,
			@Schema(types = { "integer", "null" }, description = "Santim; default 100") @Min(1) @Max(10_000) Long roundingStepMinor,
			@Schema(types = { "string", "null" }) @Size(max = 500) String changeNote,
			@NotNull @Size(max = 1_225) List<@NotNull @Valid FareTableEntryInput> entries) {

		long step() {
			return roundingStepMinor == null ? DEFAULT_ROUNDING_STEP : roundingStepMinor;
		}

	}

	@Schema(name = "FareTableEntryInput")
	public record FareTableEntryInput(@NotNull UUID fromPlaceId, @NotNull UUID toPlaceId, @NotNull Money farePerSeat) {
	}

	@Schema(name = "DistanceRuleInput")
	public record DistanceRuleInput(@NotBlank @Size(max = 32) String categoryCode, @NotNull Money base,
			@NotNull Money perKm, @NotNull Money perMinute, @NotNull Money minFare, @NotNull Money maxFare,
			@Schema(types = { "integer", "null" }, description = "Santim; default 100") @Min(1) @Max(10_000) Long roundingStepMinor,
			@Schema(types = { "string", "null" }, description = EFFECTIVE_FROM) Instant effectiveFrom,
			@Schema(types = { "string", "null" }) @Size(max = 500) String changeNote) {

		long step() {
			return roundingStepMinor == null ? DEFAULT_ROUNDING_STEP : roundingStepMinor;
		}

	}

	@Schema(name = "CommissionScopeType")
	public enum ScopeType {

		GLOBAL, CATEGORY, ROUTE

	}

	/** @param scopeRef a category code or a route id; absent for GLOBAL */
	@Schema(name = "CommissionRuleInput")
	public record CommissionRuleInput(@NotNull ScopeType scopeType,
			@Schema(types = { "string", "null" }) @Size(max = 36) String scopeRef,
			@NotNull @Min(0) @Max(10_000) Integer rateBps, @Schema(nullable = true) Money fixed,
			@Schema(types = { "string", "null" }, description = EFFECTIVE_FROM) Instant effectiveFrom,
			@Schema(types = { "string", "null" }) @Size(max = 500) String changeNote) {
	}

	@Schema(name = "PricingReturn")
	public record ReturnReason(@NotBlank @Size(max = 500) String reason) {
	}

	/**
	 * @param at the pickup instant to price at; default now
	 * @param draftFareTableId a DRAFT or PENDING_APPROVAL table to use instead of the one in effect
	 * @param draftDistanceRuleId likewise for the distance rule
	 */
	@Schema(name = "FarePreviewRequest")
	public record PreviewRequest(@NotNull UUID routeId, @NotBlank @Size(max = 32) String categoryCode,
			@Schema(types = { "string", "null" }) Instant at,
			@Schema(types = { "string", "null" }) UUID draftFareTableId,
			@Schema(types = { "string", "null" }) UUID draftDistanceRuleId) {
	}

}
