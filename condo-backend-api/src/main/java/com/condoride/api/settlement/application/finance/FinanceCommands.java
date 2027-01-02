package com.condoride.api.settlement.application.finance;

import java.time.Instant;
import java.time.LocalDate;
import java.util.UUID;

import com.condoride.api.platform.money.Money;
import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;

/** Request bodies of the finance endpoints for staff (API specification §2.9.8). */
public final class FinanceCommands {

	public static final long MAX_EVIDENCE_BYTES = 10L * 1024 * 1024;

	private FinanceCommands() {
	}

	@Schema(name = "TransferMethod")
	public enum TransferMethod {

		BANK_TRANSFER, TELEBIRR

	}

	@Schema(name = "EvidenceRequest")
	public record EvidenceRequest(@Schema(allowableValues = { "image/jpeg", "image/png", "application/pdf" }) @NotNull @Pattern(
			regexp = "image/jpeg|image/png|application/pdf",
			message = "must be image/jpeg, image/png or application/pdf") String contentType,
			@NotNull @Min(1) @Max(value = MAX_EVIDENCE_BYTES, message = "must be at most 10 MB") Long sizeBytes) {
	}

	@Schema(name = "SettlementRequest")
	public record SettlementRequest(
			@Schema(description = "ETB 1 to ETB 100,000. More than is owed becomes prepaid balance") @NotNull Money amount,
			@NotNull TransferMethod method,
			@Schema(description = "Of the bank or telebirr; stored in capitals and without spaces") @NotBlank @Size(
					max = 100) String reference,
			@Schema(description = "Today or up to 60 days ago, in Addis Ababa") @NotNull LocalDate paidOn,
			@NotNull UUID evidenceId, @Schema(types = { "string", "null" }) @Size(max = 500) String reason) {

		/** Leaves out the reference. */
		@Override
		public String toString() {
			return "SettlementRequest[amount=" + amount + ", method=" + method + "]";
		}

	}

	@Schema(name = "SentRefundRequest")
	public record SentRefundRequest(@NotNull TransferMethod method,
			@Schema(description = "Of the bank or telebirr; stored in capitals and without spaces") @NotBlank @Size(
					max = 100) String reference,
			@Schema(description = "In Addis Ababa: today or earlier, not before it was owed") @NotNull LocalDate sentOn,
			@NotNull UUID evidenceId) {

		/** Leaves out the reference. */
		@Override
		public String toString() {
			return "SentRefundRequest[method=" + method + "]";
		}

	}

	@Schema(name = "CashOverrideRequest")
	public record OverrideRequest(
			@Schema(types = { "string", "null" },
					description = "At most 30 days ahead") Instant until,
			@Schema(types = { "boolean", "null" },
					description = "true, instead of until: end the active override") Boolean end,
			@NotBlank @Size(min = 5, max = 500) String reason) {
	}

	@Schema(name = "DriverCashLimitsRequest")
	public record DriverLimitsRequest(@Schema(types = { "integer", "null" }) @Min(1) @Max(100) Integer maxRides,
			@Schema(nullable = true, description = "ETB 100 to ETB 100,000") Money maxAmount,
			@Schema(types = { "boolean", "null" },
					description = "true, without the limits: back to the general limits") Boolean useGeneral,
			@NotBlank @Size(min = 5, max = 500) String reason) {
	}

	@Schema(name = "GeneralCashLimitsRequest")
	public record GeneralLimitsRequest(@NotNull @Min(1) @Max(100) Integer maxRides,
			@Schema(description = "ETB 100 to ETB 100,000") @NotNull Money maxAmount,
			@NotBlank @Size(min = 5, max = 500) String reason) {
	}

	@Schema(name = "FinanceReason")
	public record ReasonRequest(@NotBlank @Size(min = 5, max = 500) String reason) {
	}

}
