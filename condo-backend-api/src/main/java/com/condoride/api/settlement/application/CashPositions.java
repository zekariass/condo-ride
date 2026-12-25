package com.condoride.api.settlement.application;

import java.time.Clock;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;

import com.condoride.api.booking.application.CashEligibility;
import com.condoride.api.booking.application.RideSettlement.CashStanding;
import com.condoride.api.ledger.application.Journal.Actor;
import com.condoride.api.platform.id.Ids;
import com.condoride.api.platform.money.Money;
import com.condoride.api.settlement.application.DriverAccounts.Decision;
import com.condoride.api.settlement.application.SettlementEvents.DriverCashEligibilityChanged;
import com.condoride.api.settlement.domain.CashLimits;
import com.condoride.api.settlement.domain.CashRule;
import com.condoride.api.settlement.domain.CashRule.Verdict;
import com.condoride.api.settlement.infrastructure.PositionStore;
import com.condoride.jooq.settlement.tables.records.DriverCashEligibilityHistoryRecord;
import com.condoride.jooq.settlement.tables.records.DriverCashPositionsRecord;
import org.jooq.JSONB;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import tools.jackson.databind.json.JsonMapper;

import org.springframework.context.ApplicationEventPublisher;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * What each driver owes, against the limits (payments document §8). The row of a driver is the lock for everything that
 * concerns their commission: cash bookings, completed rides, payments and corrections take it, always after the ride and
 * its bookings and before liabilities and ledger balances. So a booking either comes before the ride that reaches a
 * limit, or sees that it was reached.
 */
@Component
class CashPositions implements CashEligibility {

	private static final Logger log = LoggerFactory.getLogger(CashPositions.class);

	private final PositionStore positions;

	private final SettlementProperties properties;

	private final ApplicationEventPublisher events;

	private final JsonMapper json;

	private final TransactionTemplate tx;

	private final Clock clock;

	CashPositions(PositionStore positions, SettlementProperties properties, ApplicationEventPublisher events,
			JsonMapper json, TransactionTemplate tx, Clock clock) {
		this.positions = positions;
		this.properties = properties;
		this.events = events;
		this.json = json;
		this.tx = tx;
		this.clock = clock;
	}

	// ------------------------------------------------------------------------------------------------ booking

	@Override
	@Transactional(propagation = Propagation.MANDATORY)
	public boolean mayTakeCash(UUID driverId) {
		return judge(lockRow(driverId), clock.instant()).eligible();
	}

	@Override
	public Set<UUID> restricted(Collection<UUID> driverIds) {
		if (driverIds.isEmpty()) {
			return Set.of();
		}
		Instant now = clock.instant();
		return positions.findAll(driverIds)
			.stream()
			.filter(position -> !judge(position, now).eligible())
			.map(DriverCashPositionsRecord::getDriverId)
			.collect(Collectors.toUnmodifiableSet());
	}

	// ------------------------------------------------------------------------------------------------ settlement

	/** Without a lock, also for a driver who never needed a position. */
	CashStanding standing(UUID driverId) {
		return standing(positions.find(driverId).orElseGet(() -> fresh(driverId, clock.instant())));
	}

	CashStanding standing(DriverCashPositionsRecord position) {
		Verdict verdict = judge(position, clock.instant());
		return new CashStanding(verdict.eligible(), verdict.warning(), position.getUnsettledRidesCount(),
				position.getMaxRidesThreshold(), Money.etb(position.getOutstandingMinor()),
				Money.etb(position.getMaxAmountThresholdMinor()), properties.warningAtPercent(), verdict.overrideUntil(),
				verdict.eligible() ? null : verdict.restriction().name());
	}

	/** To change it, followed by {@link #save}. An override that has ended is recorded first. */
	@Transactional(propagation = Propagation.MANDATORY)
	DriverCashPositionsRecord lock(UUID driverId) {
		DriverCashPositionsRecord position = lockRow(driverId);
		if (position.getOverrideUntil() != null && !clock.instant().isBefore(position.getOverrideUntil())) {
			save(position.setOverrideUntil(null).setOverrideBy(null), Cause.system(Reason.OVERRIDE_ENDED), true);
		}
		return position;
	}

	/**
	 * Applies the limits in force and decides again whether the driver may take cash.
	 *
	 * @param always writes the history also when that did not change
	 */
	@Transactional(propagation = Propagation.MANDATORY)
	void save(DriverCashPositionsRecord position, Cause cause, boolean always) {
		Instant now = now();
		boolean before = position.getCashEligible();
		CashLimits limits = limits(position.getDriverId());
		position.setMaxRidesThreshold(limits.maxRides()).setMaxAmountThresholdMinor(limits.maxAmountMinor());
		Verdict verdict = judge(position, now);
		String restriction = verdict.eligible() ? null : verdict.restriction().name();
		positions.update(position.setCashEligible(verdict.eligible()).setRestrictionReason(restriction).setUpdatedAt(now));
		boolean changed = before != verdict.eligible();
		if (changed || always) {
			positions.insertHistory(new DriverCashEligibilityHistoryRecord().setId(Ids.newId())
				.setDriverId(position.getDriverId())
				.setCashEligible(verdict.eligible())
				.setUnsettledRidesCount(position.getUnsettledRidesCount())
				.setOutstandingMinor(position.getOutstandingMinor())
				.setThresholds(thresholds(position))
				.setReason(cause.reason().name())
				.setNote(cause.note())
				.setApprovalId(cause.approvalId())
				.setActorType(cause.actor().type())
				.setActorId(cause.actor().id())
				.setAt(now));
		}
		if (changed) {
			events.publishEvent(new DriverCashEligibilityChanged(Ids.newId(), position.getDriverId(), verdict.eligible(),
					restriction, cause.reason().name(), position.getUnsettledRidesCount(),
					position.getOutstandingMinor(), now));
		}
	}

	private JSONB thresholds(DriverCashPositionsRecord position) {
		Map<String, Object> thresholds = new LinkedHashMap<>();
		thresholds.put("maxRides", position.getMaxRidesThreshold());
		thresholds.put("maxAmountMinor", position.getMaxAmountThresholdMinor());
		if (position.getOverrideUntil() != null) {
			thresholds.put("overrideUntil", position.getOverrideUntil().toString());
		}
		return JSONB.valueOf(json.writeValueAsString(thresholds));
	}

	/** The driver's own, else the general ones, else the configured ones. */
	CashLimits limits(UUID driverId) {
		return positions.limits(driverId).orElseGet(this::generalLimits);
	}

	CashLimits generalLimits() {
		return positions.limits(null).orElseGet(() -> properties.defaultLimits().limits());
	}

	/**
	 * Every 5 minutes: overrides that have ended, which take effect without this but would be missing in the history,
	 * and drivers who still have old general limits because the configuration changed.
	 */
	void upkeep() {
		List<UUID> outdated = positions.outdated(generalLimits(), clock.instant());
		for (UUID driverId : outdated) {
			try {
				tx.executeWithoutResult(status -> save(lock(driverId), Cause.system(Reason.LIMITS_CHANGED), false));
			}
			catch (RuntimeException ex) {
				log.error("Could not update the cash position of driver {}", driverId, ex);
			}
		}
	}

	// ------------------------------------------------------------------------------------------------ rows

	private DriverCashPositionsRecord lockRow(UUID driverId) {
		return positions.lock(driverId).orElseGet(() -> {
			// Whoever changes the general limits then either sees this row or has finished before it is made.
			positions.keepGeneralLimits();
			positions.create(fresh(driverId, now()));
			return positions.lock(driverId).orElseThrow();
		});
	}

	private DriverCashPositionsRecord fresh(UUID driverId, Instant now) {
		CashLimits limits = limits(driverId);
		return new DriverCashPositionsRecord().setDriverId(driverId)
			.setUnsettledRidesCount(0)
			.setOutstandingMinor(0L)
			.setMaxRidesThreshold(limits.maxRides())
			.setMaxAmountThresholdMinor(limits.maxAmountMinor())
			.setCashEligible(true)
			.setUpdatedAt(now)
			.setVersion(0);
	}

	Verdict judge(DriverCashPositionsRecord position, Instant now) {
		return CashRule.judge(position.getUnsettledRidesCount(), position.getOutstandingMinor(),
				new CashLimits(position.getMaxRidesThreshold(), position.getMaxAmountThresholdMinor()),
				position.getOverrideUntil(), properties.warningAtPercent(), now);
	}

	/** Microseconds, as stored. */
	private Instant now() {
		return clock.instant().truncatedTo(ChronoUnit.MICROS);
	}

	/** {@code driver_cash_eligibility_history.reason} */
	enum Reason {

		RIDE_COMPLETED, PAYMENT_RECEIVED, COMMISSION_REVERSED, COMMISSION_WRITTEN_OFF, OVERRIDE_SET, OVERRIDE_REMOVED,
		OVERRIDE_ENDED, LIMITS_CHANGED, REPAIRED

	}

	/** @param note the words of an approved request, or {@code null} */
	record Cause(Reason reason, Actor actor, UUID approvalId, String note) {

		static Cause system(Reason reason) {
			return new Cause(reason, Actor.SYSTEM, null, null);
		}

		static Cause decided(Reason reason, Decision decision) {
			return new Cause(reason, Actor.staff(decision.approvedBy()), decision.approvalId(), decision.reason());
		}

	}

}
