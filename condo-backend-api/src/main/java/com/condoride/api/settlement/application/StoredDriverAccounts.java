package com.condoride.api.settlement.application;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.UUID;

import com.condoride.api.driver.application.DriverNames;
import com.condoride.api.ledger.application.Journal;
import com.condoride.api.ledger.application.Journal.Actor;
import com.condoride.api.ledger.application.Journal.Lines;
import com.condoride.api.ledger.application.Journal.Ref;
import com.condoride.api.ledger.application.Ledger;
import com.condoride.api.ledger.application.LedgerAccount;
import com.condoride.api.platform.id.Ids;
import com.condoride.api.platform.money.Money;
import com.condoride.api.platform.web.problem.ApiException;
import com.condoride.api.platform.web.problem.ErrorCode;
import com.condoride.api.settlement.application.CashPositions.Cause;
import com.condoride.api.settlement.application.CashPositions.Reason;
import com.condoride.api.settlement.application.CommissionPayments.Source;
import com.condoride.api.settlement.application.CommissionPayments.SourceType;
import com.condoride.api.settlement.infrastructure.LiabilityStore;
import com.condoride.api.settlement.infrastructure.PositionStore;
import com.condoride.jooq.settlement.tables.records.CashLimitsRecord;
import com.condoride.jooq.settlement.tables.records.CommissionLiabilitiesRecord;
import com.condoride.jooq.settlement.tables.records.DriverCashPositionsRecord;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

/**
 * Approved changes to drivers' accounts. Each one claims its approval first, so that doing it again finds it done, and
 * then locks the driver's position. The audit log is written with the approval.
 */
@Service
class StoredDriverAccounts implements DriverAccounts {

	static final Duration LONGEST_OVERRIDE = Duration.ofDays(30);

	private final CashPositions positions;

	private final CommissionPayments payments;

	private final PositionStore store;

	private final LiabilityStore liabilities;

	private final Ledger ledger;

	private final DriverNames drivers;

	private final Clock clock;

	StoredDriverAccounts(CashPositions positions, CommissionPayments payments, PositionStore store,
			LiabilityStore liabilities, Ledger ledger, DriverNames drivers, Clock clock) {
		this.positions = positions;
		this.payments = payments;
		this.store = store;
		this.liabilities = liabilities;
		this.ledger = ledger;
		this.drivers = drivers;
		this.clock = clock;
	}

	@Override
	@Transactional(propagation = Propagation.MANDATORY)
	public void settleManually(Decision decision, UUID driverId, Money amount) {
		if (done(decision, "MANUAL_SETTLEMENT", driverId)) {
			return;
		}
		requireDriver(driverId);
		DriverCashPositionsRecord position = positions.lock(driverId);
		payments.receive(position, new Source(SourceType.ADJUSTMENT, decision.approvalId(), LedgerAccount.BANK,
				JournalType.MANUAL_SETTLEMENT, "MANUAL_SETTLEMENT:" + decision.approvalId(), new Ref("DRIVER", driverId),
				Actor.staff(decision.approvedBy()), decision.approvalId()), amount);
		positions.save(position, Cause.decided(Reason.PAYMENT_RECEIVED, decision), false);
	}

	@Override
	@Transactional(propagation = Propagation.MANDATORY)
	public void reverse(Decision decision, UUID liabilityId) {
		if (done(decision, "LIABILITY_REVERSAL", liabilityId)) {
			return;
		}
		DriverCashPositionsRecord position = positions.lock(driverOf(liabilityId));
		CommissionLiabilitiesRecord liability = liabilities.lock(liabilityId);
		LiabilityStatus status = LiabilityStatus.valueOf(liability.getStatus());
		if (status == LiabilityStatus.REVERSED || status == LiabilityStatus.WRITTEN_OFF) {
			throw new ApiException(ErrorCode.INVALID_STATE, "problem.settlement.liabilityClosed");
		}
		Money outstanding = Money.etb(liability.getOutstandingMinor());
		Money amount = Money.etb(liability.getAmountMinor());
		String key = "LIABILITY_REVERSAL:" + decision.approvalId();
		Actor actor = Actor.staff(decision.approvedBy());
		Ref about = new Ref("RIDE", liability.getRideId());
		UUID journal = ledger.post(new Journal(JournalType.COMMISSION_REVERSAL.name(), key, about, liability.getJournalId(),
				now(), actor, decision.approvalId(),
				new Lines(position.getDriverId()).debit(LedgerAccount.COMMISSION_REVENUE, amount)
					.credit(LedgerAccount.DRIVER_COMMISSION_RECEIVABLE, outstanding)
					.credit(LedgerAccount.DRIVER_PREPAID_BALANCE, amount.minus(outstanding))
					.list()));
		close(position, liability, LiabilityStatus.REVERSED, journal);
		payments.payFromPrepaid(position, key, about, actor, decision.approvalId());
		positions.save(position, Cause.decided(Reason.COMMISSION_REVERSED, decision), false);
	}

	@Override
	@Transactional(propagation = Propagation.MANDATORY)
	public void writeOff(Decision decision, UUID liabilityId) {
		if (done(decision, "LIABILITY_WRITE_OFF", liabilityId)) {
			return;
		}
		DriverCashPositionsRecord position = positions.lock(driverOf(liabilityId));
		CommissionLiabilitiesRecord liability = liabilities.lock(liabilityId);
		Money outstanding = Money.etb(liability.getOutstandingMinor());
		if (outstanding.isZero()) {
			throw new ApiException(ErrorCode.INVALID_STATE, "problem.settlement.liabilityClosed");
		}
		UUID journal = ledger.post(new Journal(JournalType.COMMISSION_WRITE_OFF.name(),
				"LIABILITY_WRITE_OFF:" + decision.approvalId(), new Ref("RIDE", liability.getRideId()), null, now(),
				Actor.staff(decision.approvedBy()), decision.approvalId(),
				new Lines(position.getDriverId()).debit(LedgerAccount.BAD_DEBT_EXPENSE, outstanding)
					.credit(LedgerAccount.DRIVER_COMMISSION_RECEIVABLE, outstanding)
					.list()));
		close(position, liability, LiabilityStatus.WRITTEN_OFF, journal);
		positions.save(position, Cause.decided(Reason.COMMISSION_WRITTEN_OFF, decision), false);
	}

	@Override
	@Transactional(propagation = Propagation.MANDATORY)
	public void override(Decision decision, UUID driverId, Instant until) {
		if (done(decision, "CASH_OVERRIDE", driverId)) {
			return;
		}
		requireDriver(driverId);
		// It was in the future when it was asked for, but the approval can come days later.
		if (until != null && (!until.isAfter(clock.instant()) || until.isAfter(clock.instant().plus(LONGEST_OVERRIDE)))) {
			throw new ApiException(ErrorCode.INVALID_STATE, "problem.settlement.overridePeriod", LONGEST_OVERRIDE.toDays());
		}
		DriverCashPositionsRecord position = positions.lock(driverId);
		position.setOverrideUntil(until == null ? null : until.truncatedTo(ChronoUnit.MICROS))
			.setOverrideBy(until == null ? null : decision.approvedBy());
		positions.save(position,
				Cause.decided(until == null ? Reason.OVERRIDE_REMOVED : Reason.OVERRIDE_SET, decision), true);
	}

	@Override
	@Transactional(propagation = Propagation.MANDATORY)
	public void setLimits(Decision decision, UUID driverId, Limits limits) {
		if (driverId == null && limits == null) {
			throw new IllegalArgumentException("there are always general limits");
		}
		if (done(decision, "CASH_LIMITS", driverId)) {
			return;
		}
		CashLimitsRecord row = new CashLimitsRecord().setId(Ids.newId())
			.setDriverId(driverId)
			.setMaxRides(limits == null ? null : limits.maxRides())
			.setMaxAmountMinor(limits == null ? null : santim(limits.maxOutstanding()))
			.setApprovalId(decision.approvalId())
			.setCreatedBy(decision.requestedBy());
		Cause cause = Cause.decided(Reason.LIMITS_CHANGED, decision);
		if (driverId != null) {
			requireDriver(driverId);
			DriverCashPositionsRecord position = positions.lock(driverId);
			store.insert(row.setCreatedAt(now()));
			positions.save(position, cause, true);
			return;
		}
		// Positions that are being created now have to be finished, so that nobody keeps the old limits.
		store.lockGeneralLimits();
		store.insert(row.setCreatedAt(now()));
		List<UUID> everybody = store.driverIds();
		everybody.forEach(id -> positions.save(positions.lock(id), cause, false));
	}

	/** @throws IllegalStateException when the approval was used for something else */
	private boolean done(Decision decision, String action, UUID targetId) {
		if (store.claim(decision.approvalId(), action, targetId, now())) {
			return false;
		}
		if (!store.claimedFor(decision.approvalId(), action, targetId)) {
			throw new IllegalStateException("approval " + decision.approvalId() + " was used for something else");
		}
		return true;
	}

	private void requireDriver(UUID driverId) {
		if (!drivers.firstNames(List.of(driverId)).containsKey(driverId)) {
			throw new ApiException(ErrorCode.NOT_FOUND);
		}
	}

	private UUID driverOf(UUID liabilityId) {
		return liabilities.find(liabilityId).orElseThrow(() -> new ApiException(ErrorCode.NOT_FOUND)).getDriverId();
	}

	private void close(DriverCashPositionsRecord position, CommissionLiabilitiesRecord liability,
			LiabilityStatus status, UUID journal) {
		long outstanding = liability.getOutstandingMinor();
		if (outstanding > 0) {
			position.setUnsettledRidesCount(position.getUnsettledRidesCount() - 1)
				.setOutstandingMinor(position.getOutstandingMinor() - outstanding);
		}
		liabilities.update(liability.setOutstandingMinor(0L)
			.setReducedMinor(outstanding)
			.setStatus(status.name())
			.setClosingJournalId(journal)
			.setSettledAt(now()));
	}

	/** {@link Money#plus} refuses anything but ETB. */
	private static long santim(Money amount) {
		return Money.etb(0).plus(amount).amountMinor();
	}

	/** Microseconds, as stored. */
	private Instant now() {
		return clock.instant().truncatedTo(ChronoUnit.MICROS);
	}

}
