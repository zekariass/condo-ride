package com.condoride.api.settlement.application.finance;

import java.net.URI;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import com.condoride.api.admin.application.ApprovalViews.Approval;
import com.condoride.api.driver.application.DriverDirectory.DriverContact;
import com.condoride.api.platform.money.Money;
import com.condoride.api.settlement.application.WalletViews.TransactionType;
import io.swagger.v3.oas.annotations.media.Schema;

/** Response shapes of the finance endpoints for staff (API specification §2.9.8). */
public final class FinanceViews {

	private FinanceViews() {
	}

	/**
	 * @param commissionThisMonth of the rides completed since the first of the month in Addis Ababa, without what was
	 * reversed
	 * @param settledThisMonth commission paid since then, by transfer or from prepaid balances
	 * @param refundsToSend to passengers, also those that wait for an approval
	 */
	@Schema(name = "FinanceSummary")
	public record FinanceSummary(Money outstanding, int driversOwing, int driversRestricted, int driversNearLimit,
			int pendingApprovals, Money commissionThisMonth, Money settledThisMonth, int refundsToSend) {
	}

	@Schema(name = "CashPositionDriver")
	public record PositionDriver(UUID id, String name, String phoneMasked) {

		static PositionDriver of(DriverContact driver) {
			return new PositionDriver(driver.id(), driver.name(), driver.phoneMasked());
		}

	}

	/** {@code RESTRICTED}: a limit is reached, no new cash bookings. {@code OVERRIDE}: cash is allowed whatever is owed. */
	@Schema(name = "CashPositionState")
	public enum PositionState {

		OK, NEAR_LIMIT, RESTRICTED, OVERRIDE

	}

	public enum PositionFilter {

		OWING, NEAR_LIMIT, RESTRICTED, OWN_LIMITS, ALL

	}

	/** @param ownLimits the limits are the driver's own, not the general ones */
	@Schema(name = "CashPosition")
	public record CashPosition(PositionDriver driver, int unsettledRides, int maxRides, Money outstanding,
			Money maxOutstanding, Money prepaid, PositionState state,
			@Schema(types = { "string", "null" }, description = "Only while the override is active") Instant overrideUntil,
			@Schema(types = { "string", "null" }) Instant oldestOwedSince, boolean ownLimits) {
	}

	/** @param pending open requests about the driver or one of their liabilities; absent for operations */
	@Schema(name = "CashPositionDetail")
	public record CashPositionDetail(PositionDriver driver, int unsettledRides, int maxRides, Money outstanding,
			Money maxOutstanding, Money prepaid, PositionState state,
			@Schema(types = { "string", "null" }, description = "Only while the override is active") Instant overrideUntil,
			@Schema(types = { "string", "null" }) Instant oldestOwedSince, boolean ownLimits,
			@Schema(types = { "array", "null" }) List<Approval> pending,
			List<EligibilityChange> history) {

		static CashPositionDetail of(CashPosition position, List<Approval> pending,
				List<EligibilityChange> history) {
			return new CashPositionDetail(position.driver(), position.unsettledRides(), position.maxRides(),
					position.outstanding(), position.maxOutstanding(), position.prepaid(), position.state(),
					position.overrideUntil(), position.oldestOwedSince(), position.ownLimits(), pending, history);
		}

	}

	/** @param by the staff member, absent when the system did it */
	@Schema(name = "CashEligibilityChange")
	public record EligibilityChange(Instant at, boolean eligible, String reason, int unsettledRides, Money outstanding,
			@Schema(types = { "string", "null" }) String by) {
	}

	public enum LiabilityFilter {

		OPEN, CLOSED

	}

	/** @param plate of the vehicle on that ride */
	@Schema(name = "AdminLiability")
	public record AdminLiability(UUID id, UUID rideId, LiabilityRoute route, String plate, Instant completedAt,
			Money cashFares, Money amount, Money outstanding,
			@Schema(allowableValues = { "OPEN", "PARTIALLY_SETTLED", "SETTLED", "REVERSED", "WRITTEN_OFF" }) String status) {
	}

	@Schema(name = "AdminLiabilityRoute")
	public record LiabilityRoute(String code, String nameEn, String nameAm) {
	}

	/**
	 * @param type says which way the money went; amounts are positive
	 * @param reference of the transfer, for payments; {@code approvalId} and {@code reference} not for operations
	 */
	@Schema(name = "AdminWalletTransaction")
	public record AdminTransaction(String id, Instant at, TransactionType type, Money amount,
			@Schema(types = { "string", "null" }) UUID rideId, @Schema(types = { "string", "null" }) String routeCode,
			@Schema(types = { "string", "null" }) UUID approvalId,
			@Schema(types = { "string", "null" }) String reference) {
	}

	/**
	 * @param since absent while the configured defaults apply
	 * @param warningAtPercent from this share of either limit on a driver is near the limit
	 */
	@Schema(name = "CashLimits")
	public record GeneralCashLimits(int maxRides, Money maxAmount, @Schema(types = { "string", "null" }) Instant since,
			@Schema(nullable = true) Approval pending, int driversWithOwnLimits,
			int warningAtPercent) {
	}

	@Schema(name = "EvidenceUpload")
	public record EvidenceUpload(UUID evidenceId, EvidenceUploadTarget upload) {
	}

	/** PUT the file to {@code url} with exactly these headers. */
	@Schema(name = "EvidenceUploadTarget")
	public record EvidenceUploadTarget(URI url, Map<String, String> headers, Instant expiresAt) {

		/** The URL lets anyone upload: keep it out of logs. */
		@Override
		public String toString() {
			return "EvidenceUploadTarget[expiresAt=" + expiresAt + "]";
		}

	}

	@Schema(name = "EvidenceLink")
	public record EvidenceLink(URI url, String contentType, Instant expiresAt) {

		/** The URL shows the file to anyone: keep it out of logs. */
		@Override
		public String toString() {
			return "EvidenceLink[expiresAt=" + expiresAt + "]";
		}

	}

}
