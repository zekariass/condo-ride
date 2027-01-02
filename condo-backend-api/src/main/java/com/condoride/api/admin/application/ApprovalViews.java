package com.condoride.api.admin.application;

import java.time.Instant;
import java.time.LocalDate;
import java.util.UUID;

import com.condoride.api.platform.money.Money;
import io.swagger.v3.oas.annotations.media.Schema;

/** Response shapes of the approval endpoints (API specification §2.9.7). */
public final class ApprovalViews {

	private ApprovalViews() {
	}

	/** @param mine the caller asked for it, so somebody else must decide */
	@Schema(name = "Approval")
	public record Approval(UUID id,
			@Schema(allowableValues = { "MANUAL_SETTLEMENT", "LIABILITY_REVERSAL", "LIABILITY_WRITE_OFF", "CASH_OVERRIDE",
					"CASH_LIMITS", "REWARD_START", "REWARD_BUDGET", "REWARD_REVERSAL", "REFUND_SENT" }) String type,
			ApprovalStatus status, ApprovalTarget target, ApprovalDetails details, String reason,
			StaffReference requestedBy, Instant requestedAt, Instant expiresAt,
			@Schema(nullable = true) StaffReference decidedBy,
			@Schema(types = { "string", "null" }) Instant decidedAt,
			@Schema(types = { "string", "null" }) String decisionReason, int version, boolean mine) {
	}

	@Schema(name = "ApprovalTarget")
	public record ApprovalTarget(@Schema(allowableValues = { "DRIVER", "LIABILITY", "GENERAL", "REWARD_PROGRAMME",
			"REWARD_GIVEN", "REFUND" }) String type, String id,
			@Schema(description = "The name of the driver or passenger, \"All drivers\", or the name of the programme") String label) {
	}

	@Schema(name = "StaffReference")
	public record StaffReference(UUID id, String name) {
	}

	/**
	 * What the approver needs to know, as it was when the request was made. Which members are there depends on the type.
	 *
	 * @param until CASH_OVERRIDE: absent when the request ends the override
	 * @param maxRides CASH_LIMITS: absent together with {@code maxAmount} when the driver returns to the general limits
	 */
	@Schema(name = "ApprovalDetails")
	public record ApprovalDetails(@Schema(nullable = true) Money amount,
			@Schema(types = { "string", "null" }, allowableValues = { "BANK_TRANSFER", "TELEBIRR" }) String method,
			@Schema(types = { "string", "null" }) String reference,
			@Schema(types = { "string", "null" }, format = "date") LocalDate paidOn,
			@Schema(types = { "boolean", "null" }) Boolean evidenceUrlAvailable,
			@Schema(types = { "string", "null" },
					description = "CASH_OVERRIDE; absent when the request ends the override") Instant until,
			@Schema(types = { "integer", "null" },
					description = "CASH_LIMITS; absent when the driver returns to the general limits") Integer maxRides,
			@Schema(nullable = true) Money maxAmount, @Schema(types = { "integer", "null" }) Integer currentMaxRides,
			@Schema(nullable = true) Money currentMaxAmount, @Schema(types = { "string", "null" }) UUID rideId,
			@Schema(types = { "string", "null" }) String routeCode, @Schema(nullable = true) Money outstanding,
			@Schema(types = { "string", "null" }, format = "uuid") UUID programmeId,
			@Schema(types = { "string", "null" }, allowableValues = { "CASH_REWARD", "COMMISSION_FREE_JOURNEY", "CASHBACK",
					"REFERRAL" }) String programmeKind,
			@Schema(nullable = true, description = "REWARD_BUDGET: the budget until now") Money previousAmount,
			@Schema(types = { "integer", "null" },
					description = "REWARD_REVERSAL: free journeys that are left") Integer journeys,
			@Schema(types = { "string", "null" }, description = "REFUND_SENT: of the booking") String bookingCode) {
	}

}
