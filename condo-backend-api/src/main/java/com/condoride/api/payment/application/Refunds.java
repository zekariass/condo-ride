package com.condoride.api.payment.application;

import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.temporal.ChronoUnit;
import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

import com.condoride.api.payment.application.PaymentCodes.Provider;
import com.condoride.api.payment.application.PaymentCodes.Purpose;
import com.condoride.api.payment.application.PaymentCodes.RefundReason;
import com.condoride.api.payment.application.PaymentCodes.RefundStatus;
import com.condoride.api.payment.application.PaymentEvents.RefundSent;
import com.condoride.api.payment.infrastructure.PaymentStore;
import com.condoride.api.platform.id.Ids;
import com.condoride.api.platform.money.Money;
import com.condoride.api.platform.web.problem.ApiException;
import com.condoride.api.platform.web.problem.ErrorCode;
import com.condoride.jooq.payment.tables.records.PaymentIntentsRecord;
import com.condoride.jooq.payment.tables.records.RefundsRecord;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import org.springframework.context.ApplicationEventPublisher;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

/**
 * Money that goes back to the person who paid it (payments document §6.9). It is written down here the moment it is
 * owed; no provider has an adapter that sends it, so a person does and writes that down too.
 */
@Service
public class Refunds {

	private static final Logger log = LoggerFactory.getLogger(Refunds.class);

	private final PaymentStore store;

	private final ApplicationEventPublisher events;

	private final Clock clock;

	Refunds(PaymentStore store, ApplicationEventPublisher events, Clock clock) {
		this.store = store;
		this.events = events;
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

	/**
	 * Somebody has sent the money. In the transaction that books it.
	 *
	 * @throws ApiException {@code INVALID_STATE} when it was sent before
	 * @return the amount
	 */
	@Transactional(propagation = Propagation.MANDATORY)
	public Money sent(UUID refundId, Transfer transfer) {
		RefundsRecord refund = store.lockRefund(refundId).orElseThrow(() -> new ApiException(ErrorCode.NOT_FOUND));
		if (!RefundStatus.MANUAL_PENDING.name().equals(refund.getStatus())) {
			throw new ApiException(ErrorCode.INVALID_STATE, "problem.finance.refundSent");
		}
		Instant now = clock.instant().truncatedTo(ChronoUnit.MICROS);
		store.update(new RefundsRecord().setId(refundId)
			.setStatus(RefundStatus.SUCCEEDED.name())
			.setMethod(transfer.method())
			.setReference(transfer.reference())
			.setSentOn(transfer.sentOn())
			.setRecordedBy(transfer.recordedBy())
			.setApprovalId(transfer.approvalId())
			.setCompletedAt(now));
		PaymentIntentsRecord payment = store.payment(refund.getPaymentIntentId());
		events.publishEvent(new RefundSent(Ids.newId(), refundId, Purpose.valueOf(payment.getPurpose()),
				payment.getSubjectId(), refund.getAmountMinor(), refund.getCurrency(), now));
		return new Money(refund.getAmountMinor(), refund.getCurrency());
	}

	/** Whether this transfer has paid a refund. Takes no lock. */
	public boolean transferUsed(String method, String reference) {
		return store.refundTransferUsed(method, reference);
	}

	public Optional<Owed> find(UUID refundId) {
		return findAll(List.of(refundId)).stream().findFirst();
	}

	/** In no order; unknown ids are left out. */
	public List<Owed> findAll(Collection<UUID> refundIds) {
		return refundIds.isEmpty() ? List.of() : store.refunds(refundIds);
	}

	/**
	 * Those still to be sent, who waits longest first; or those that were sent, the latest first.
	 *
	 * @param only of these people or for this, or {@code null} for all
	 * @param after the last one of the page before, or {@code null}
	 */
	public List<Owed> list(boolean sent, Only only, Position after, int limit) {
		return store.refunds(sent, only, after, limit);
	}

	public Totals waiting() {
		return store.refundsWaiting();
	}

	public Totals sentSince(Instant from) {
		return store.refundsSentSince(from);
	}

	/** What goes back or went back, by what the payments were for; without those of which nothing does. */
	public Map<UUID, Refund> of(Collection<UUID> subjectIds) {
		return subjectIds.isEmpty() ? Map.of() : store.refundsOf(subjectIds);
	}

	/** @param sent all of it, as far as we know */
	public record Refund(Money amount, boolean sent) {
	}

	/** How the money was sent. @param approvalId where a second person had to agree, else {@code null} */
	public record Transfer(String method, String reference, LocalDate sentOn, UUID recordedBy, UUID approvalId) {

		/** Leaves out the reference. */
		@Override
		public String toString() {
			return "Transfer[method=" + method + "]";
		}

	}

	/**
	 * A refund with the payment that it is part of.
	 *
	 * @param subjectId what the payment was for, a booking
	 * @param transfer {@code null} until it was sent, like {@code sentAt}
	 * @param sentAt when it was written down
	 */
	public record Owed(UUID id, UUID payerId, UUID subjectId, Money amount, RefundReason reason, Instant owedSince,
			Payment payment, Transfer transfer, Instant sentAt) {
	}

	/** @param reference ours, which the provider shows too; {@code providerReference} can be missing */
	public record Payment(Money amount, Instant at, Provider provider, String reference, String providerReference) {
	}

	public record Only(Collection<UUID> payerIds, Collection<UUID> subjectIds) {
	}

	public record Position(Instant at, UUID id) {
	}

	/** @param oldest {@code null} when there is none */
	public record Totals(int count, Money amount, Instant oldest) {
	}

}
