package com.condoride.api.settlement.application.finance;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.temporal.ChronoUnit;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;
import java.util.regex.Pattern;

import com.condoride.api.admin.application.ApprovalQueries;
import com.condoride.api.admin.application.ApprovalViews.Approval;
import com.condoride.api.admin.application.Approvals;
import com.condoride.api.admin.application.Approvals.NewRequest;
import com.condoride.api.booking.application.RideRoutes;
import com.condoride.api.platform.money.Money;
import com.condoride.api.platform.time.TimeConfig;
import com.condoride.api.platform.web.problem.ApiException;
import com.condoride.api.platform.web.problem.ErrorCode;
import com.condoride.api.platform.web.problem.FieldErrors;
import com.condoride.api.settlement.application.finance.FinanceCommands.DriverLimitsRequest;
import com.condoride.api.settlement.application.finance.FinanceCommands.GeneralLimitsRequest;
import com.condoride.api.settlement.application.finance.FinanceCommands.OverrideRequest;
import com.condoride.api.settlement.application.finance.FinanceCommands.SettlementRequest;
import com.condoride.api.settlement.application.finance.FinanceCommands.TransferMethod;
import com.condoride.api.settlement.application.finance.FinanceReads.Limits;
import com.condoride.api.settlement.application.finance.FinanceViews.PositionState;
import com.condoride.api.settlement.application.finance.TransferEvidence.CheckedFile;
import com.condoride.api.settlement.infrastructure.finance.EvidenceStore;
import com.condoride.api.settlement.infrastructure.finance.LiabilityReads;
import com.condoride.api.settlement.infrastructure.finance.LiabilityReads.Liability;
import com.condoride.jooq.settlement.tables.records.DriverCashPositionsRecord;

import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * What finance officers ask for (payments document §6.5a, §8.6, §11). Nothing here changes an account: each call leaves
 * a request that a finance approver decides, with what the approver needs to know as it is now.
 */
@Service
public class FinanceRequests {

	private static final Money MIN_TRANSFER = Money.birr(1);

	private static final Money MAX_TRANSFER = Money.birr(100_000);

	private static final int MAX_PAID_DAYS_AGO = 60;

	private static final Money MIN_LIMIT = Money.birr(100);

	private static final Money MAX_LIMIT = Money.birr(100_000);

	private static final Duration MAX_OVERRIDE = Duration.ofDays(30);

	private static final Pattern REFERENCE = Pattern.compile("[A-Z0-9/._#-]{3,64}");

	private static final int MIN_REASON = 5;

	private final Approvals approvals;

	private final ApprovalQueries queries;

	private final FinanceReads reads;

	private final LiabilityReads liabilities;

	private final TransferEvidence evidence;

	private final EvidenceStore evidenceStore;

	private final RideRoutes rideRoutes;

	private final TransactionTemplate tx;

	private final Clock clock;

	FinanceRequests(Approvals approvals, ApprovalQueries queries, FinanceReads reads, LiabilityReads liabilities,
			TransferEvidence evidence, EvidenceStore evidenceStore, RideRoutes rideRoutes, TransactionTemplate tx,
			Clock clock) {
		this.approvals = approvals;
		this.queries = queries;
		this.reads = reads;
		this.liabilities = liabilities;
		this.evidence = evidence;
		this.evidenceStore = evidenceStore;
		this.rideRoutes = rideRoutes;
		this.tx = tx;
		this.clock = clock;
	}

	/** A transfer that arrived in Condo Ride's account. */
	public Approval settlement(UUID staffId, UUID driverId, SettlementRequest request) {
		reads.requireDriver(driverId);
		String method = request.method().name();
		String reference = validate(request);
		// Asked again under the lock; here it saves the officer the wait for the file check.
		requireUnused(method, reference);
		CheckedFile file = evidence.check(staffId, request.evidenceId());
		boolean sent = false;
		try {
			Approval approval = tx.execute(status -> {
				evidenceStore.lockReference(method, reference);
				requireUnused(method, reference);
				Map<String, Object> payload = new LinkedHashMap<>();
				payload.put(FinancePayload.DRIVER_ID, driverId);
				payload.put(FinancePayload.AMOUNT_MINOR, request.amount().amountMinor());
				payload.put(FinancePayload.METHOD, method);
				payload.put(FinancePayload.REFERENCE, reference);
				Map<String, Object> summary = new LinkedHashMap<>();
				summary.put("amount", request.amount());
				summary.put("method", method);
				summary.put("reference", reference);
				summary.put("paidOn", request.paidOn());
				summary.put("evidenceUrlAvailable", true);
				summary.put("outstanding", Money.etb(reads.positionOf(driverId).getOutstandingMinor()));
				UUID id = approvals.request(new NewRequest(FinancePayload.MANUAL_SETTLEMENT,
						FinancePayload.TARGET_DRIVER, driverId.toString(), payload, summary, reason(request), staffId));
				evidence.attach(file, id);
				return queries.get(staffId, id);
			});
			sent = true;
			return approval;
		}
		finally {
			if (!sent) {
				evidence.discard(file);
			}
		}
	}

	/** Lets a driver take cash until then, whatever is owed, or ends that. */
	public Approval override(UUID staffId, UUID driverId, OverrideRequest request) {
		reads.requireDriver(driverId);
		String reason = reason(request.reason());
		Instant now = now();
		if ((request.until() == null) != Boolean.TRUE.equals(request.end())) {
			throw FieldErrors.of("until", "send either until or end: true");
		}
		Instant until = request.until() == null ? null : request.until().truncatedTo(ChronoUnit.MICROS);
		if (until != null && (!until.isAfter(now) || until.isAfter(now.plus(MAX_OVERRIDE)))) {
			throw FieldErrors.of("until", "must be in the next " + MAX_OVERRIDE.toDays() + " days");
		}
		return tx.execute(status -> {
			DriverCashPositionsRecord position = reads.positionOf(driverId);
			if (until == null && reads.state(position, now) != PositionState.OVERRIDE) {
				throw new ApiException(ErrorCode.INVALID_STATE, "problem.finance.noOverride");
			}
			Map<String, Object> payload = new LinkedHashMap<>();
			payload.put(FinancePayload.DRIVER_ID, driverId);
			Map<String, Object> summary = new LinkedHashMap<>();
			if (until != null) {
				payload.put(FinancePayload.UNTIL, until.toString());
				summary.put("until", until);
			}
			putCurrent(summary, position);
			return send(staffId, FinancePayload.CASH_OVERRIDE, FinancePayload.TARGET_DRIVER, driverId.toString(), payload,
					summary, reason);
		});
	}

	public Approval driverLimits(UUID staffId, UUID driverId, DriverLimitsRequest request) {
		reads.requireDriver(driverId);
		String reason = reason(request.reason());
		boolean general = Boolean.TRUE.equals(request.useGeneral());
		FieldErrors errors = new FieldErrors();
		if (general) {
			if (request.maxRides() != null || request.maxAmount() != null) {
				errors.add("useGeneral", "must be sent without limits");
			}
		}
		else {
			if (request.maxRides() == null) {
				errors.add("maxRides", "is required");
			}
			if (request.maxAmount() == null) {
				errors.add("maxAmount", "is required");
			}
			else {
				checkAmount(errors, "maxAmount", request.maxAmount(), MIN_LIMIT, MAX_LIMIT);
			}
		}
		errors.throwIfAny();
		return tx.execute(status -> {
			if (general && !reads.hasOwnLimits(driverId)) {
				throw new ApiException(ErrorCode.INVALID_STATE, "problem.finance.noOwnLimits");
			}
			Map<String, Object> payload = new LinkedHashMap<>();
			payload.put(FinancePayload.DRIVER_ID, driverId);
			Map<String, Object> summary = new LinkedHashMap<>();
			if (!general) {
				putNew(payload, summary, request.maxRides(), request.maxAmount());
			}
			putCurrent(summary, reads.positionOf(driverId));
			return send(staffId, FinancePayload.CASH_LIMITS, FinancePayload.TARGET_DRIVER, driverId.toString(), payload,
					summary, reason);
		});
	}

	public Approval generalLimits(UUID staffId, GeneralLimitsRequest request) {
		String reason = reason(request.reason());
		FieldErrors errors = new FieldErrors();
		checkAmount(errors, "maxAmount", request.maxAmount(), MIN_LIMIT, MAX_LIMIT);
		errors.throwIfAny();
		return tx.execute(status -> {
			Limits current = reads.generalLimits();
			Map<String, Object> payload = new LinkedHashMap<>();
			payload.put(FinancePayload.GENERAL_LIMITS, "true");
			Map<String, Object> summary = new LinkedHashMap<>();
			putNew(payload, summary, request.maxRides(), request.maxAmount());
			summary.put("currentMaxRides", current.maxRides());
			summary.put("currentMaxAmount", Money.etb(current.maxAmountMinor()));
			return send(staffId, FinancePayload.CASH_LIMITS, FinancePayload.TARGET_GENERAL,
					FinancePayload.TARGET_GENERAL, payload, summary, reason);
		});
	}

	/** The ride should not have cost commission; also possible once it was paid. */
	public Approval reversal(UUID staffId, UUID liabilityId, String reason) {
		Liability liability = liability(liabilityId);
		if ("REVERSED".equals(liability.status()) || "WRITTEN_OFF".equals(liability.status())) {
			throw liabilityClosed();
		}
		return liabilityRequest(staffId, FinancePayload.LIABILITY_REVERSAL, liability, reason);
	}

	public Approval writeOff(UUID staffId, UUID liabilityId, String reason) {
		Liability liability = liability(liabilityId);
		if (liability.outstandingMinor() == 0) {
			throw liabilityClosed();
		}
		return liabilityRequest(staffId, FinancePayload.LIABILITY_WRITE_OFF, liability, reason);
	}

	private Approval liabilityRequest(UUID staffId, String type, Liability liability, String typedReason) {
		String reason = reason(typedReason);
		String routeCode = rideRoutes.of(List.of(liability.rideId())).get(liability.rideId()).code();
		return tx.execute(status -> send(staffId, type, FinancePayload.TARGET_LIABILITY, liability.id().toString(),
				Map.of(FinancePayload.DRIVER_ID, liability.driverId()),
				Map.of("amount", Money.etb(liability.amountMinor()), "outstanding",
						Money.etb(liability.outstandingMinor()), "rideId", liability.rideId(), "routeCode", routeCode),
				reason));
	}

	private Approval send(UUID staffId, String type, String targetType, String targetId, Map<String, Object> payload,
			Map<String, Object> summary, String reason) {
		return queries.get(staffId,
				approvals.request(new NewRequest(type, targetType, targetId, payload, summary, reason, staffId)));
	}

	private Liability liability(UUID id) {
		return liabilities.find(id).orElseThrow(() -> new ApiException(ErrorCode.NOT_FOUND));
	}

	private void requireUnused(String method, String reference) {
		if (queries.openOrExecuted(FinancePayload.MANUAL_SETTLEMENT,
				Map.of(FinancePayload.METHOD, method, FinancePayload.REFERENCE, reference))) {
			throw new ApiException(ErrorCode.REFERENCE_ALREADY_USED);
		}
	}

	/** @return the reference as it is stored */
	private String validate(SettlementRequest request) {
		FieldErrors errors = new FieldErrors();
		checkAmount(errors, "amount", request.amount(), MIN_TRANSFER, MAX_TRANSFER);
		String reference = request.reference().replaceAll("[\\s\\p{Z}]", "").toUpperCase(Locale.ROOT);
		if (!REFERENCE.matcher(reference).matches()) {
			errors.add("reference", "must be 3 to 64 letters, digits or / . _ # -");
		}
		LocalDate today = LocalDate.now(clock.withZone(TimeConfig.ADDIS_ABABA));
		if (request.paidOn().isAfter(today) || request.paidOn().isBefore(today.minusDays(MAX_PAID_DAYS_AGO))) {
			errors.add("paidOn", "must be today or at most " + MAX_PAID_DAYS_AGO + " days ago");
		}
		if (request.reason() != null && !request.reason().isBlank() && request.reason().strip().length() < MIN_REASON) {
			errors.add("reason", "must have at least " + MIN_REASON + " characters");
		}
		errors.throwIfAny();
		return reference;
	}

	/** Optional here, because the evidence speaks for itself. */
	private static String reason(SettlementRequest request) {
		if (request.reason() != null && !request.reason().isBlank()) {
			return request.reason().strip();
		}
		return request.method() == TransferMethod.TELEBIRR ? "Telebirr transfer received" : "Bank transfer received";
	}

	private static String reason(String typed) {
		if (typed.strip().length() < MIN_REASON) {
			throw FieldErrors.of("reason", "must have at least " + MIN_REASON + " characters");
		}
		return typed.strip();
	}

	private static void checkAmount(FieldErrors errors, String field, Money amount, Money min, Money max) {
		if (!Money.ETB.equals(amount.currency())) {
			errors.add(field, "must be in ETB");
		}
		else if (min.isGreaterThan(amount) || amount.isGreaterThan(max)) {
			errors.add(field, "must be between " + min.amountMinor() + " and " + max.amountMinor() + " santim");
		}
	}

	private static void putNew(Map<String, Object> payload, Map<String, Object> summary, int maxRides, Money maxAmount) {
		payload.put(FinancePayload.MAX_RIDES, maxRides);
		payload.put(FinancePayload.MAX_AMOUNT_MINOR, maxAmount.amountMinor());
		summary.put("maxRides", maxRides);
		summary.put("maxAmount", maxAmount);
	}

	private static void putCurrent(Map<String, Object> summary, DriverCashPositionsRecord position) {
		summary.put("currentMaxRides", position.getMaxRidesThreshold());
		summary.put("currentMaxAmount", Money.etb(position.getMaxAmountThresholdMinor()));
		summary.put("outstanding", Money.etb(position.getOutstandingMinor()));
	}

	private static ApiException liabilityClosed() {
		return new ApiException(ErrorCode.INVALID_STATE, "problem.settlement.liabilityClosed");
	}

	private Instant now() {
		return clock.instant().truncatedTo(ChronoUnit.MICROS);
	}

}
