package com.condoride.api.settlement.application;

import java.time.Clock;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.Set;
import java.util.UUID;

import com.condoride.api.ledger.application.Journal;
import com.condoride.api.ledger.application.Journal.Actor;
import com.condoride.api.ledger.application.Journal.Lines;
import com.condoride.api.ledger.application.Journal.Ref;
import com.condoride.api.ledger.application.Ledger;
import com.condoride.api.ledger.application.LedgerAccount;
import com.condoride.api.payment.application.PaymentCodes.Provider;
import com.condoride.api.payment.application.PaymentCodes.Purpose;
import com.condoride.api.payment.application.PaymentReceiver;
import com.condoride.api.settlement.application.CashPositions.Cause;
import com.condoride.api.settlement.application.CashPositions.Reason;
import com.condoride.api.settlement.application.CommissionPayments.Source;
import com.condoride.api.settlement.application.CommissionPayments.SourceType;
import com.condoride.jooq.settlement.tables.records.DriverCashPositionsRecord;

import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

/** Books what drivers paid online, once the provider has confirmed it (payments document §6.4, §6.5). */
@Component
class OnlineReceipts implements PaymentReceiver {

	private final CashPositions positions;

	private final CommissionPayments payments;

	private final Ledger ledger;

	private final Clock clock;

	OnlineReceipts(CashPositions positions, CommissionPayments payments, Ledger ledger, Clock clock) {
		this.positions = positions;
		this.payments = payments;
		this.ledger = ledger;
		this.clock = clock;
	}

	@Override
	public Set<Purpose> purposes() {
		return Set.of(Purpose.DRIVER_DEPOSIT, Purpose.DRIVER_SETTLEMENT);
	}

	@Override
	@Transactional(propagation = Propagation.MANDATORY)
	public void lock(UUID payerId, UUID subjectId) {
		positions.lock(payerId);
	}

	/** Where the money is until the provider transfers it to the bank. */
	static LedgerAccount clearing(Provider provider) {
		return switch (provider) {
			case CHAPA -> LedgerAccount.CLEARING_CHAPA;
			case ARIFPAY -> LedgerAccount.CLEARING_ARIFPAY;
		};
	}

	/** Whatever is left, or was paid by something else in the meantime, is prepaid and pays the rest that is owed. */
	@Override
	@Transactional(propagation = Propagation.MANDATORY)
	public void received(ReceivedPayment payment) {
		UUID driverId = payment.payerId();
		DriverCashPositionsRecord position = positions.lock(driverId);
		LedgerAccount clearing = clearing(payment.provider());
		Actor driver = Actor.driver(driverId);
		Ref about = new Ref("PAYMENT", payment.id());
		String key = "PAYMENT:" + payment.id();
		if (payment.purpose() == Purpose.DRIVER_DEPOSIT) {
			Instant now = clock.instant().truncatedTo(ChronoUnit.MICROS);
			ledger.post(new Journal(JournalType.PREPAID_DEPOSIT.name(), key, about, null, now, driver, null,
					new Lines(driverId).debit(clearing, payment.amount().minus(payment.fee()))
						.debit(LedgerAccount.GATEWAY_FEE_EXPENSE, payment.fee())
						.credit(LedgerAccount.DRIVER_PREPAID_BALANCE, payment.amount())
						.list()));
		}
		else {
			payments.receiveOnline(position, new Source(SourceType.DIRECT_PAYMENT, payment.id(), clearing,
					JournalType.DIRECT_SETTLEMENT, key, about, driver, null), payment.amount(), payment.fee(),
					payment.targets());
		}
		payments.payFromPrepaid(position, key, about, driver, null);
		positions.save(position, new Cause(Reason.PAYMENT_RECEIVED, driver, null, null), false);
	}

}
