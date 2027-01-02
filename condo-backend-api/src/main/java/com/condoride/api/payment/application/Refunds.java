package com.condoride.api.payment.application;

import java.time.Clock;
import java.time.temporal.ChronoUnit;
import java.util.Collection;
import java.util.Map;
import java.util.UUID;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import com.condoride.jooq.payment.tables.records.RefundsRecord;
import com.condoride.api.payment.application.PaymentCodes.RefundReason;
import com.condoride.api.payment.application.PaymentCodes.RefundStatus;
import com.condoride.api.payment.infrastructure.PaymentStore;
import com.condoride.api.platform.id.Ids;
import com.condoride.api.platform.money.Money;

/**
 * Money that goes back to the person who paid it (payments document §6.9). It is written down here the moment it is
 * owed; no provider has an adapter that sends it, so a person does.
 */
@Service
public class Refunds {

	private static final Logger log = LoggerFactory.getLogger(Refunds.class);

	private final PaymentStore store;

	private final Clock clock;

	Refunds(PaymentStore store, Clock clock) {
		this.store = store;
		this.clock = clock;
	}

	/**
	 * In the transaction of whatever makes it owed, which has booked it too. Never more than was paid, and once for each
	 * reason.
	 */
	@Transactional(propagation = Propagation.MANDATORY)
	public UUID owe(UUID paymentId, Money amount, RefundReason reason) {
		Money paid = Payments.amount(store.lock(paymentId));
		if (amount.isGreaterThan(paid.minus(new Money(store.refunded(paymentId), paid.currency())))) {
			throw new IllegalStateException("more would go back of payment " + paymentId + " than was paid");
		}
		UUID id = Ids.newId();
		store.insert(new RefundsRecord().setId(id)
			.setPaymentIntentId(paymentId)
			.setAmountMinor(amount.amountMinor())
			.setCurrency(amount.currency())
			.setReason(reason.name())
			.setStatus(RefundStatus.MANUAL_PENDING.name())
			.setCreatedAt(clock.instant().truncatedTo(ChronoUnit.MICROS)));
		log.info("Payment {} goes back, in part or whole ({})", paymentId, reason);
		return id;
	}

	/** What goes back or went back, by what the payments were for; without those of which nothing does. */
	public Map<UUID, Refund> of(Collection<UUID> subjectIds) {
		return subjectIds.isEmpty() ? Map.of() : store.refundsOf(subjectIds);
	}

	/** @param sent all of it, as far as we know */
	public record Refund(Money amount, boolean sent) {
	}

}
