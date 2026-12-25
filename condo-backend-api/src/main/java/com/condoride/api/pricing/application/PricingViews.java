package com.condoride.api.pricing.application;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

import com.condoride.api.platform.money.Money;
import com.condoride.api.pricing.application.PricingCommands.ScopeType;
import com.condoride.api.pricing.domain.RuleStatus;
import io.swagger.v3.oas.annotations.media.Schema;

/** Response shapes of the admin pricing endpoints (API specification §2.9.5). */
public final class PricingViews {

	private PricingViews() {
	}

	@Schema(name = "FareTable")
	public record FareTable(UUID id, UUID routeId, String routeCode, String categoryCode, int version,
			RuleStatus status, Instant effectiveFrom, @Schema(types = { "string", "null" }) Instant effectiveTo,
			long roundingStepMinor, @Schema(types = { "string", "null" }) String changeNote,
			@Schema(types = { "string", "null" }) String returnReason,
			@Schema(types = { "string", "null" }) UUID createdById,
			@Schema(types = { "string", "null" }) String createdByName,
			@Schema(types = { "string", "null" }) UUID submittedById,
			@Schema(types = { "string", "null" }) String submittedByName,
			@Schema(types = { "string", "null" }) String approvedByName, Instant createdAt,
			List<FareTableEntry> entries) {

		public FareTable {
			entries = List.copyOf(entries);
		}

	}

	@Schema(name = "FareTableEntry")
	public record FareTableEntry(UUID fromPlaceId, String fromNameEn, UUID toPlaceId, String toNameEn,
			Money farePerSeat) {
	}

	@Schema(name = "DistanceRule")
	public record DistanceRule(UUID id, String categoryCode, Money base, Money perKm, Money perMinute, Money minFare,
			Money maxFare, long roundingStepMinor, int version, RuleStatus status, Instant effectiveFrom,
			@Schema(types = { "string", "null" }) Instant effectiveTo,
			@Schema(types = { "string", "null" }) String changeNote,
			@Schema(types = { "string", "null" }) String returnReason,
			@Schema(types = { "string", "null" }) UUID createdById,
			@Schema(types = { "string", "null" }) String createdByName,
			@Schema(types = { "string", "null" }) UUID submittedById,
			@Schema(types = { "string", "null" }) String submittedByName,
			@Schema(types = { "string", "null" }) String approvedByName, Instant createdAt) {
	}

	/** @param fixed absent when zero */
	@Schema(name = "CommissionRule")
	public record CommissionRule(UUID id, ScopeType scopeType, @Schema(types = { "string", "null" }) String scopeRef,
			int rateBps, @Schema(nullable = true) Money fixed, int version, RuleStatus status, Instant effectiveFrom,
			@Schema(types = { "string", "null" }) Instant effectiveTo,
			@Schema(types = { "string", "null" }) String changeNote,
			@Schema(types = { "string", "null" }) String returnReason,
			@Schema(types = { "string", "null" }) UUID createdById,
			@Schema(types = { "string", "null" }) String createdByName,
			@Schema(types = { "string", "null" }) UUID submittedById,
			@Schema(types = { "string", "null" }) String submittedByName,
			@Schema(types = { "string", "null" }) String approvedByName, Instant createdAt) {
	}

	@Schema(name = "FareSource")
	public enum FareSource {

		FARE_TABLE, DISTANCE_RULE

	}

	/** @param sections every pair a passenger could book: forward, pickup allowed at from, drop-off allowed at to */
	@Schema(name = "FarePreview")
	public record FarePreview(UUID routeVersionId, PreviewPrice fullRoute, List<PreviewSection> sections) {

		public FarePreview {
			sections = List.copyOf(sections);
		}

	}

	@Schema(name = "FarePreviewSection")
	public record PreviewSection(UUID fromPlaceId, String fromNameEn, UUID toPlaceId, String toNameEn, int distanceM,
			FareSource source, PreviewPrice price) {
	}

	/** One seat. */
	@Schema(name = "FarePreviewPrice")
	public record PreviewPrice(Money farePerSeat, Money commission, Money driverNet, List<PreviewLine> lines) {

		public PreviewPrice {
			lines = List.copyOf(lines);
		}

	}

	/** @param code FIXED_FARE, BASE, DISTANCE, TIME, MINIMUM_FARE, MAXIMUM_FARE, DIRECTIONAL or ROUNDING */
	@Schema(name = "FareLine")
	public record PreviewLine(String code, Money amount) {
	}

}
