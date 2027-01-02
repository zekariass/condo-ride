package com.condoride.api.settlement.application;

import java.time.Clock;
import java.time.temporal.ChronoUnit;
import java.util.UUID;

import com.condoride.api.ledger.application.Journal;
import com.condoride.api.ledger.application.Journal.Actor;
import com.condoride.api.ledger.application.Journal.Lines;
import com.condoride.api.ledger.application.Journal.Ref;
import com.condoride.api.ledger.application.Ledger;
import com.condoride.api.ledger.application.LedgerAccount;
import com.condoride.api.payment.application.Refunds;
import com.condoride.api.payment.application.Refunds.Transfer;
import com.condoride.api.platform.money.Money;

import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

/** Books what staff have sent back to a passenger from Condo Ride's account (payments document §6.9). */
@Component
public class SentRefunds {

	private final Refunds refunds;

	private final Ledger ledger;

	private final Clock clock;

	SentRefunds(Refunds refunds, Ledger ledger, Clock clock) {
		this.refunds = refunds;
		this.ledger = ledger;
		this.clock = clock;
	}

	/** Refuses one that was sent before. */
	@Transactional(propagation = Propagation.MANDATORY)
	public void sent(UUID refundId, Transfer transfer) {
		Money amount = refunds.sent(refundId, transfer);
		ledger.post(new Journal(JournalType.REFUND_SENT.name(), "REFUND_SENT:" + refundId, new Ref("REFUND", refundId),
				null, clock.instant().truncatedTo(ChronoUnit.MICROS), Actor.staff(transfer.recordedBy()),
				transfer.approvalId(),
				new Lines(null).debit(LedgerAccount.REFUNDS_PAYABLE, amount).credit(LedgerAccount.BANK, amount).list()));
	}

}
