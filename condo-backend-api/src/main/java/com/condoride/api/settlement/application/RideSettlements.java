package com.condoride.api.settlement.application;

import java.time.Clock;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.function.Function;
import java.util.function.Predicate;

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
import com.condoride.api.settlement.application.CommissionPayments.Source;
import com.condoride.api.settlement.application.CommissionPayments.SourceType;
import com.condoride.api.settlement.infrastructure.EarningsStore;
import com.condoride.api.settlement.infrastructure.LiabilityStore;
import com.condoride.jooq.settlement.tables.records.CommissionLiabilitiesRecord;
import com.condoride.jooq.settlement.tables.records.DriverCashPositionsRecord;
import com.condoride.jooq.settlement.tables.records.RideEarningsRecord;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

/**
 * A completed ride in money (payments document §6.2, §6.3, §8.3): what passengers paid online goes to the driver without
 * the commission, and for collected cash the driver owes it. What is owed is paid at once from the online fares of this
 * ride, then from the prepaid balance, the oldest first.
 */
@Service
class RideSettlements implements RideSettlement {

	private final CashPositions positions;

	private final CommissionPayments payments;

	private final LiabilityStore liabilities;

	private final EarningsStore earnings;

	private final Ledger ledger;

	private final CommissionWaivers waivers;

	private final Clock clock;

	RideSettlements(CashPositions positions, CommissionPayments payments, LiabilityStore liabilities,
			EarningsStore earnings, Ledger ledger, CommissionWaivers waivers, Clock clock) {
		this.positions = positions;
		this.payments = payments;
		this.liabilities = liabilities;
		this.earnings = earnings;
		this.ledger = ledger;
		this.waivers = waivers;
		this.clock = clock;
	}

	@Override
	@Transactional(propagation = Propagation.MANDATORY)
	public Settled settle(CompletedRide ride) {
		Predicate<Paid> inCash = paid -> paid == Paid.CASH;
		Money fares = sum(ride.bookings(), inCash, Carried::fare);
		Money commission = sum(ride.bookings(), inCash, Carried::commission);
		Money online = sum(ride.bookings(), Paid::online, Carried::fare);
		Money onlineSurcharges = sum(ride.bookings(), Paid::online, Carried::pickupSurcharge);
		Money onlineCommission = sum(ride.bookings(), Paid::online, Carried::commission);
		DriverCashPositionsRecord position = positions.lock(ride.driverId());
		// After the lock, so that a driver's liabilities are as old as their order says.
		Instant now = clock.instant().truncatedTo(ChronoUnit.MICROS);
		Actor driver = Actor.driver(ride.driverId());
		Ref about = new Ref("RIDE", ride.rideId());
		String key = "RIDE_COMPLETED:" + ride.rideId();
		List<UUID> journals = new ArrayList<>();
		Money owed = Money.etb(0);
		Money fromPrepaid = Money.etb(0);
		Money fromEarnings = Money.etb(0);
		Money all = commission.plus(onlineCommission);
		Money waived = all.isZero() ? all : waivers.waive(ride.driverId(), ride.rideId(), all, ride.completedAt());
		// A free journey takes off what the driver would owe first, then what would be kept of the online fares.
		Money due = waived.isGreaterThan(commission) ? Money.etb(0) : commission.minus(waived);
		Money kept = onlineCommission.minus(waived.minus(commission.minus(due)));
		Money held = online.plus(onlineSurcharges);
		Money earned = held.minus(kept);
		if (!held.isZero()) {
			journals.add(ledger.post(new Journal(JournalType.ONLINE_FARES.name(), key + ":ONLINE", about, null,
					ride.completedAt(), driver, null,
					new Lines(ride.driverId()).debit(LedgerAccount.BOOKING_FUNDS_HELD, held)
						.credit(LedgerAccount.DRIVER_EARNINGS_PAYABLE, earned)
						.credit(LedgerAccount.COMMISSION_REVENUE, kept)
						.list())));
		}
		UUID liability = null;
		if (!due.isZero()) {
			UUID journal = ledger.post(new Journal(JournalType.CASH_COMMISSION.name(), key + ":COMMISSION", about, null,
					ride.completedAt(), driver, null,
					new Lines(ride.driverId()).debit(LedgerAccount.DRIVER_COMMISSION_RECEIVABLE, due)
						.credit(LedgerAccount.COMMISSION_REVENUE, due)
						.list()));
			journals.add(journal);
			liability = Ids.newId();
			liabilities.insert(new CommissionLiabilitiesRecord().setId(liability)
				.setDriverId(ride.driverId())
				.setRideId(ride.rideId())
				.setCommissionMinor(due.amountMinor())
				.setTaxMinor(0L)
				.setAmountMinor(due.amountMinor())
				.setOutstandingMinor(due.amountMinor())
				.setReducedMinor(0L)
				.setStatus(LiabilityStatus.OPEN.name())
				.setJournalId(journal)
				.setCreatedAt(now));
			position.setUnsettledRidesCount(position.getUnsettledRidesCount() + 1)
				.setOutstandingMinor(position.getOutstandingMinor() + due.amountMinor());
		}
		if (!earned.isZero() && position.getOutstandingMinor() > 0) {
			CommissionPayments.Paid proceeds = payments.payFromBalance(position,
					new Source(SourceType.DIGITAL_PROCEEDS, null, LedgerAccount.DRIVER_EARNINGS_PAYABLE,
							JournalType.PROCEEDS_APPLIED, key + ":PROCEEDS", about, driver, null),
					earned);
			journals.add(proceeds.journal());
			fromEarnings = proceeds.commission();
		}
		if (liability != null) {
			CommissionPayments.Paid prepaid = payments.payFromPrepaid(position, key, about, driver, null);
			if (prepaid.journal() != null) {
				journals.add(prepaid.journal());
			}
			fromPrepaid = prepaid.commission();
			owed = Money.etb(liabilities.find(liability).orElseThrow().getOutstandingMinor());
		}
		if (liability != null || !fromEarnings.isZero()) {
			positions.save(position, new Cause(Reason.RIDE_COMPLETED, driver, null, null), false);
		}
		earnings.insert(new RideEarningsRecord().setRideId(ride.rideId())
			.setDriverId(ride.driverId())
			.setCompletedAt(ride.completedAt())
			.setRiders(ride.bookings()
				.stream()
				.filter(booking -> booking.paid() != Paid.DIGITAL_KEPT)
				.mapToInt(Carried::seats)
				.sum())
			.setSeatsOffered(ride.seatsOffered())
			.setDigitalFaresMinor(online.amountMinor())
			.setCashFaresMinor(fares.amountMinor())
			.setPickupSurchargesMinor(
					sum(ride.bookings(), inCash, Carried::pickupSurcharge).plus(onlineSurcharges).amountMinor())
			.setCommissionDigitalMinor(onlineCommission.amountMinor())
			.setCommissionCashMinor(commission.amountMinor())
			.setWaivedMinor(waived.amountMinor())
			.setTaxMinor(0L)
			.setNetToEarningsMinor(earned.amountMinor())
			.setJournalIds(journals.toArray(UUID[]::new))
			.setComputedAt(now));
		return new Settled(waived, owed, fromEarnings, fromPrepaid, Money.etb(position.getOutstandingMinor()),
				positions.standing(position));
	}

	/** {@link Money#plus} refuses anything but ETB. */
	private static Money sum(List<Carried> bookings, Predicate<Paid> which, Function<Carried, Money> amount) {
		return bookings.stream()
			.filter(booking -> which.test(booking.paid()))
			.map(amount)
			.reduce(Money.etb(0), Money::plus);
	}

}
