package com.condoride.api.settlement.application;

import java.time.Clock;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.UUID;

import com.condoride.api.booking.application.OnlineFares;
import com.condoride.api.ledger.application.Journal;
import com.condoride.api.ledger.application.Journal.Actor;
import com.condoride.api.ledger.application.Journal.Lines;
import com.condoride.api.ledger.application.Journal.Ref;
import com.condoride.api.ledger.application.Ledger;
import com.condoride.api.ledger.application.LedgerAccount;
import com.condoride.api.payment.application.PaymentCodes.RefundReason;
import com.condoride.api.payment.application.PaymentReceiver.ReceivedPayment;
import com.condoride.api.payment.application.Refunds;
import com.condoride.api.platform.money.Money;

import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

/** What passengers paid online, until their ride ends ({@link RideSettlements}) or the money goes back. */
@Component
class HeldFares implements OnlineFares {

	private final Ledger ledger;

	private final Refunds refunds;

	private final Clock clock;

	HeldFares(Ledger ledger, Refunds refunds, Clock clock) {
		this.ledger = ledger;
		this.refunds = refunds;
		this.clock = clock;
	}

	/** The fee of the provider is Condo Ride's expense. */
	@Override
	@Transactional(propagation = Propagation.MANDATORY)
	public void received(UUID bookingId, ReceivedPayment payment) {
		ledger.post(new Journal(JournalType.FARE_RECEIVED.name(), "PAYMENT:" + payment.id(),
				new Ref("PAYMENT", payment.id()), null, now(), Actor.passenger(payment.payerId()), null,
				new Lines(payment.payerId())
					.debit(OnlineReceipts.clearing(payment.provider()), payment.amount().minus(payment.fee()))
					.debit(LedgerAccount.GATEWAY_FEE_EXPENSE, payment.fee())
					.credit(LedgerAccount.BOOKING_FUNDS_HELD, payment.amount(), booking(bookingId))
					.list()));
	}

	@Override
	@Transactional(propagation = Propagation.MANDATORY)
	public void giveBack(UUID bookingId, UUID paymentId, Money amount, RefundReason reason) {
		UUID refund = refunds.owe(paymentId, amount, reason);
		ledger.post(new Journal(JournalType.FARE_GIVEN_BACK.name(), "REFUND:" + refund, new Ref("REFUND", refund), null,
				now(), Actor.SYSTEM, null,
				new Lines(null).debit(LedgerAccount.BOOKING_FUNDS_HELD, amount, booking(bookingId))
					.credit(LedgerAccount.REFUNDS_PAYABLE, amount)
					.list()));
	}

	private static Ref booking(UUID bookingId) {
		return new Ref("BOOKING", bookingId);
	}

	private Instant now() {
		return clock.instant().truncatedTo(ChronoUnit.MICROS);
	}

}
