package com.condoride.api.settlement.application;

import java.time.Clock;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.function.Function;

import com.condoride.api.booking.application.RideSettlement;
import com.condoride.api.ledger.application.Journal;
import com.condoride.api.ledger.application.Journal.Actor;
import com.condoride.api.ledger.application.Journal.Lines;
import com.condoride.api.ledger.application.Journal.Ref;
import com.condoride.api.ledger.application.Ledger;
import com.condoride.api.ledger.application.LedgerAccount;
import com.condoride.api.platform.id.Ids;
import com.condoride.api.platform.money.Money;
import com.condoride.api.settlement.application.CashPositions.Cause;
import com.condoride.api.settlement.application.CashPositions.Reason;
import com.condoride.api.settlement.infrastructure.EarningsStore;
import com.condoride.api.settlement.infrastructure.LiabilityStore;
import com.condoride.jooq.settlement.tables.records.CommissionLiabilitiesRecord;
import com.condoride.jooq.settlement.tables.records.DriverCashPositionsRecord;
import com.condoride.jooq.settlement.tables.records.RideEarningsRecord;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

/**
 * A completed ride in money (payments document §6.3, §8.3): its earnings, and for collected cash the commission the
 * driver now owes, less what the prepaid balance pays at once.
 */
@Service
class RideSettlements implements RideSettlement {

	private final CashPositions positions;

	private final CommissionPayments payments;

	private final LiabilityStore liabilities;

	private final EarningsStore earnings;

	private final Ledger ledger;

	private final Clock clock;

	RideSettlements(CashPositions positions, CommissionPayments payments, LiabilityStore liabilities,
			EarningsStore earnings, Ledger ledger, Clock clock) {
		this.positions = positions;
		this.payments = payments;
		this.liabilities = liabilities;
		this.earnings = earnings;
		this.ledger = ledger;
		this.clock = clock;
	}

	@Override
	@Transactional(propagation = Propagation.MANDATORY)
	public Settled settle(CompletedRide ride) {
		if (ride.bookings().stream().anyMatch(booking -> booking.paid() == Paid.DIGITAL)) {
			// Nothing can take a digital payment before M6, and the driver would lose the money without a word.
			throw new IllegalStateException("ride " + ride.rideId() + " has digital payments, which cannot be settled yet");
		}
		Money fares = sum(ride.bookings(), Carried::fare);
		Money commission = sum(ride.bookings(), Carried::commission);
		DriverCashPositionsRecord position = positions.lock(ride.driverId());
		// After the lock, so that a driver's liabilities are as old as their order says.
		Instant now = clock.instant().truncatedTo(ChronoUnit.MICROS);
		Actor driver = Actor.driver(ride.driverId());
		Ref about = new Ref("RIDE", ride.rideId());
		String key = "RIDE_COMPLETED:" + ride.rideId();
		List<UUID> journals = new ArrayList<>();
		Money owed = Money.etb(0);
		Money fromPrepaid = Money.etb(0);
		if (!commission.isZero()) {
			UUID journal = ledger.post(new Journal(JournalType.CASH_COMMISSION.name(), key + ":COMMISSION", about, null,
					ride.completedAt(), driver, null,
					new Lines(ride.driverId()).debit(LedgerAccount.DRIVER_COMMISSION_RECEIVABLE, commission)
						.credit(LedgerAccount.COMMISSION_REVENUE, commission)
						.list()));
			journals.add(journal);
			UUID liability = Ids.newId();
			liabilities.insert(new CommissionLiabilitiesRecord().setId(liability)
				.setDriverId(ride.driverId())
				.setRideId(ride.rideId())
				.setCommissionMinor(commission.amountMinor())
				.setTaxMinor(0L)
				.setAmountMinor(commission.amountMinor())
				.setOutstandingMinor(commission.amountMinor())
				.setReducedMinor(0L)
				.setStatus(LiabilityStatus.OPEN.name())
				.setJournalId(journal)
				.setCreatedAt(now));
			position.setUnsettledRidesCount(position.getUnsettledRidesCount() + 1)
				.setOutstandingMinor(position.getOutstandingMinor() + commission.amountMinor());
			CommissionPayments.Paid prepaid = payments.payFromPrepaid(position, key, about, driver, null);
			if (prepaid.journal() != null) {
				journals.add(prepaid.journal());
			}
			fromPrepaid = prepaid.commission();
			owed = Money.etb(liabilities.find(liability).orElseThrow().getOutstandingMinor());
			positions.save(position, new Cause(Reason.RIDE_COMPLETED, driver, null, null), false);
		}
		earnings.insert(new RideEarningsRecord().setRideId(ride.rideId())
			.setDriverId(ride.driverId())
			.setCompletedAt(ride.completedAt())
			.setRiders(ride.bookings().stream().mapToInt(Carried::seats).sum())
			.setSeatsOffered(ride.seatsOffered())
			.setDigitalFaresMinor(0L)
			.setCashFaresMinor(fares.amountMinor())
			.setCommissionDigitalMinor(0L)
			.setCommissionCashMinor(commission.amountMinor())
			.setWaivedMinor(0L)
			.setTaxMinor(0L)
			.setNetToEarningsMinor(0L)
			.setJournalIds(journals.toArray(UUID[]::new))
			.setComputedAt(now));
		return new Settled(owed, fromPrepaid, Money.etb(position.getOutstandingMinor()), positions.standing(position));
	}

	/** Of cash that was collected; {@link Money#plus} refuses anything but ETB. */
	private static Money sum(List<Carried> bookings, Function<Carried, Money> amount) {
		return bookings.stream()
			.filter(booking -> booking.paid() == Paid.CASH)
			.map(amount)
			.reduce(Money.etb(0), Money::plus);
	}

}
