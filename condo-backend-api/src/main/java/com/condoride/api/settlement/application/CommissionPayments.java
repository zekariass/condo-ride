package com.condoride.api.settlement.application;

import java.time.Clock;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.UUID;

import com.condoride.api.ledger.application.Journal;
import com.condoride.api.ledger.application.Journal.Actor;
import com.condoride.api.ledger.application.Journal.Lines;
import com.condoride.api.ledger.application.Journal.Ref;
import com.condoride.api.ledger.application.Ledger;
import com.condoride.api.ledger.application.LedgerAccount;
import com.condoride.api.platform.id.Ids;
import com.condoride.api.platform.money.Money;
import com.condoride.api.settlement.infrastructure.LiabilityStore;
import com.condoride.jooq.settlement.tables.records.CommissionLiabilitiesRecord;
import com.condoride.jooq.settlement.tables.records.DriverCashPositionsRecord;
import com.condoride.jooq.settlement.tables.records.SettlementAllocationsRecord;

import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

/**
 * Pays commission, the oldest first, from whatever source (payments document §8.4). Every part is recorded with its
 * source, and one journal is posted for the whole. The caller has locked the driver's position and saves it afterwards.
 */
@Component
class CommissionPayments {

	private final LiabilityStore liabilities;

	private final Ledger ledger;

	private final Clock clock;

	CommissionPayments(LiabilityStore liabilities, Ledger ledger, Clock clock) {
		this.liabilities = liabilities;
		this.ledger = ledger;
		this.clock = clock;
	}

	/**
	 * Money that came in from outside. What is left when nothing is owed any more becomes prepaid balance.
	 *
	 * @param received above zero
	 */
	@Transactional(propagation = Propagation.MANDATORY)
	Paid receive(DriverCashPositionsRecord position, Source source, Money received) {
		if (received.amountMinor() <= 0) {
			throw new IllegalArgumentException("a payment needs an amount above zero");
		}
		// Money#plus refuses anything but ETB.
		return pay(position, source, Money.etb(0).plus(received).amountMinor(), true, 0, Set.of());
	}

	/**
	 * Like {@link #receive}, through a payment provider that keeps a fee, which Condo Ride bears.
	 *
	 * @param chosen the liabilities that the driver chose; empty for all, the oldest first
	 */
	@Transactional(propagation = Propagation.MANDATORY)
	Paid receiveOnline(DriverCashPositionsRecord position, Source source, Money received, Money fee, Set<UUID> chosen) {
		return pay(position, source, Money.etb(0).plus(received).amountMinor(), true, fee.amountMinor(), chosen);
	}

	/** From a balance of the driver. What is left stays there; with nothing to pay, nothing is posted. */
	@Transactional(propagation = Propagation.MANDATORY)
	Paid payFromBalance(DriverCashPositionsRecord position, Source source, Money available) {
		return pay(position, source, available.amountMinor(), false, 0, Set.of());
	}

	/** {@link #payFromBalance} with everything the driver has prepaid. @param key of the event that allows it */
	@Transactional(propagation = Propagation.MANDATORY)
	Paid payFromPrepaid(DriverCashPositionsRecord position, String key, Ref about, Actor actor, UUID approvalId) {
		Money prepaid = ledger.balance(LedgerAccount.DRIVER_PREPAID_BALANCE, position.getDriverId());
		return payFromBalance(position, new Source(SourceType.PREPAID_BALANCE, null, LedgerAccount.DRIVER_PREPAID_BALANCE,
				JournalType.PREPAID_APPLIED, key + ":PREPAID", about, actor, approvalId), prepaid);
	}

	private Paid pay(DriverCashPositionsRecord position, Source source, long available, boolean keepRest, long fee,
			Set<UUID> chosen) {
		List<Share> shares = available == 0 ? List.of() : shares(position.getDriverId(), available, chosen);
		long paid = shares.stream().mapToLong(Share::amount).sum();
		long rest = available - paid;
		if (paid == 0 && !keepRest) {
			return new Paid(null, Money.etb(0), Money.etb(rest));
		}
		Instant now = clock.instant().truncatedTo(ChronoUnit.MICROS);
		Lines lines = new Lines(position.getDriverId())
			.debit(source.account(), Money.etb((keepRest ? available : paid) - fee))
			.debit(LedgerAccount.GATEWAY_FEE_EXPENSE, Money.etb(fee))
			.credit(LedgerAccount.DRIVER_COMMISSION_RECEIVABLE, Money.etb(paid),
					shares.size() == 1 ? new Ref("RIDE", shares.getFirst().liability().getRideId()) : null);
		if (keepRest) {
			lines.credit(LedgerAccount.DRIVER_PREPAID_BALANCE, Money.etb(rest));
		}
		UUID journal = ledger.post(new Journal(source.journalType().name(), source.key(), source.about(), null, now,
				source.actor(), source.approvalId(), lines.list()));
		for (Share share : shares) {
			CommissionLiabilitiesRecord liability = share.liability();
			liabilities.insert(new SettlementAllocationsRecord().setId(Ids.newId())
				.setLiabilityId(liability.getId())
				.setSourceType(source.type().name())
				.setSourceRef(source.ref() == null ? journal : source.ref())
				.setAmountMinor(share.amount())
				.setJournalId(journal)
				.setCreatedAt(now));
			long left = liability.getOutstandingMinor() - share.amount();
			liabilities.update(liability.setOutstandingMinor(left)
				.setStatus(left == 0 ? LiabilityStatus.SETTLED.name() : LiabilityStatus.PARTIALLY_SETTLED.name())
				.setSettledAt(left == 0 ? now : null));
			if (left == 0) {
				position.setUnsettledRidesCount(position.getUnsettledRidesCount() - 1);
			}
		}
		position.setOutstandingMinor(position.getOutstandingMinor() - paid);
		return new Paid(journal, Money.etb(paid), Money.etb(rest));
	}

	/** @param chosen empty for all */
	private List<Share> shares(UUID driverId, long available, Set<UUID> chosen) {
		List<Share> shares = new ArrayList<>();
		long left = available;
		for (CommissionLiabilitiesRecord liability : liabilities.lockOpen(driverId)) {
			if (left == 0) {
				break;
			}
			if (!chosen.isEmpty() && !chosen.contains(liability.getId())) {
				continue;
			}
			long amount = Math.min(left, liability.getOutstandingMinor());
			shares.add(new Share(liability, amount));
			left -= amount;
		}
		return shares;
	}

	/** {@code settlement_allocations.source_type}, those in use. */
	enum SourceType {

		PREPAID_BALANCE,
		/** The driver used what Condo Ride owes them, such as a reward. */
		EARNINGS_BALANCE,
		/** A verified online payment. */
		DIRECT_PAYMENT,
		/** Earnings of a digitally paid ride (M6). */
		DIGITAL_PROCEEDS,
		/** A transfer that finance recorded. */
		ADJUSTMENT

	}

	/**
	 * @param ref what paid, once per liability; {@code null}: the journal itself
	 * @param account that is debited
	 * @param key of the journal
	 */
	record Source(SourceType type, UUID ref, LedgerAccount account, JournalType journalType, String key, Ref about,
			Actor actor, UUID approvalId) {
	}

	/** @param journal {@code null} when nothing was posted; {@code rest} of what was available */
	record Paid(UUID journal, Money commission, Money rest) {
	}

	private record Share(CommissionLiabilitiesRecord liability, long amount) {
	}

}
