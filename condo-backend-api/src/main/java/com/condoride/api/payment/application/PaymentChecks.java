package com.condoride.api.payment.application;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import com.condoride.api.payment.application.PaymentCodes.Provider;
import com.condoride.api.payment.application.PaymentCodes.Purpose;
import com.condoride.api.payment.application.PaymentCodes.Source;
import com.condoride.api.payment.application.PaymentCodes.Status;
import com.condoride.api.payment.application.PaymentProvider.Lookup;
import com.condoride.api.payment.application.PaymentProvider.Outcome;
import com.condoride.api.payment.application.PaymentProvider.ProviderUnavailableException;
import com.condoride.api.payment.application.PaymentProvider.Verification;
import com.condoride.api.payment.application.PaymentReceiver.ReceivedPayment;
import com.condoride.api.payment.infrastructure.PaymentStore;
import com.condoride.api.platform.id.Ids;
import com.condoride.api.platform.metrics.Tally;
import com.condoride.api.platform.money.Money;
import com.condoride.jooq.payment.tables.records.PaymentIntentsRecord;
import com.condoride.jooq.payment.tables.records.ReconciliationExceptionsRecord;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.core.task.TaskExecutor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * Asks the providers what became of payments; nothing else ever makes a payment succeed (payments document §1). Claim,
 * then ask without any transaction, then record, so several instances can do it at once. An answer that comes twice
 * changes nothing the second time.
 */
@Service
class PaymentChecks {

	private static final Logger log = LoggerFactory.getLogger(PaymentChecks.class);

	private final PaymentStore store;

	private final Map<Provider, PaymentProvider> providers = new EnumMap<>(Provider.class);

	private final Map<Purpose, PaymentReceiver> receivers = new EnumMap<>(Purpose.class);

	private final PaymentsProperties properties;

	private final TaskExecutor executor;

	private final TransactionTemplate tx;

	private final Clock clock;

	private final Tally tally;

	PaymentChecks(PaymentStore store, List<PaymentProvider> providers, List<PaymentReceiver> receivers,
			PaymentsProperties properties, @Qualifier("applicationTaskExecutor") TaskExecutor executor,
			TransactionTemplate tx, Clock clock, Tally tally) {
		this.store = store;
		providers.forEach(provider -> this.providers.put(provider.code(), provider));
		receivers.forEach(receiver -> receiver.purposes().forEach(purpose -> this.receivers.put(purpose, receiver)));
		this.properties = properties;
		this.executor = executor;
		this.tx = tx;
		this.clock = clock;
		this.tally = tally;
		for (Purpose purpose : Purpose.values()) {
			tally.startAtZero(Payments.TALLY, "purpose", purpose.name(), "outcome", Status.SUCCEEDED.name());
			tally.startAtZero(Payments.TALLY, "purpose", purpose.name(), "outcome", Status.UNDER_REVIEW.name());
		}
	}

	/** Everything that is due. A provider that does not answer ends the round: the next one is soon enough. */
	void run() {
		boolean goOn = true;
		while (goOn) {
			goOn = check(null);
		}
	}

	/** One payment that is due, without making anybody wait. Should it fail, the job does it. */
	void soon(UUID id) {
		if (!properties.checkAtOnce()) {
			return;
		}
		try {
			executor.execute(() -> check(id));
		}
		catch (RuntimeException ex) {
			log.warn("A payment waits for the job ({})", ex.getClass().getSimpleName());
		}
	}

	/** @return whether there may be more to do */
	private boolean check(UUID only) {
		Instant now = now();
		PaymentIntentsRecord due = tx
			.execute(status -> store.claimDue(only, now, now.plus(properties.lease())).orElse(null));
		if (due == null) {
			return false;
		}
		try {
			PaymentProvider provider = providers.get(Provider.valueOf(due.getProvider()));
			if (provider == null) {
				throw new ProviderUnavailableException("not configured");
			}
			Verification answer = provider.verify(new Lookup(due.getReference(), due.getProviderReference()));
			record(due, answer);
			return true;
		}
		catch (ProviderUnavailableException ex) {
			log.warn("{} did not say what became of payment {} ({})", due.getProvider(), due.getId(), ex.getMessage());
			record(due, Verification.of(Outcome.PENDING));
			return false;
		}
		catch (RuntimeException ex) {
			// It is due again when the lease ends.
			log.error("Could not check payment {}", due.getId(), ex);
			return true;
		}
	}

	private void record(PaymentIntentsRecord claimed, Verification answer) {
		tx.executeWithoutResult(status -> {
			PaymentReceiver receiver = receivers.get(Purpose.valueOf(claimed.getPurpose()));
			if (answer.outcome() == Outcome.SUCCEEDED) {
				receiver.lock(claimed.getPayerUserId(), claimed.getSubjectId());
			}
			PaymentIntentsRecord payment = store.lock(claimed.getId());
			if (Status.valueOf(payment.getStatus()).isFinal()) {
				return;
			}
			if (answer.outcome() == Outcome.SUCCEEDED) {
				succeeded(payment, answer, claimed.getNotified() ? Source.WEBHOOK : Source.POLL, receiver);
			}
			else {
				goOn(payment, answer.outcome());
			}
		});
	}

	private void succeeded(PaymentIntentsRecord payment, Verification answer, Source source, PaymentReceiver receiver) {
		Money expected = Payments.amount(payment);
		Money paid = answer.amount();
		Money fee = answer.fee() == null ? Money.zero(expected.currency()) : answer.fee();
		boolean right = expected.equals(paid) && fee.currency().equals(expected.currency()) && !fee.isNegative()
				&& !fee.isGreaterThan(expected);
		Status status = right ? Status.SUCCEEDED : Status.UNDER_REVIEW;
		Instant now = now();
		store.update(new PaymentIntentsRecord().setId(payment.getId())
			.setStatus(status.name())
			.setVerifiedAmountMinor(paid == null ? null : paid.amountMinor())
			.setVerifiedCurrency(paid == null ? null : paid.currency())
			.setProviderFeeMinor(fee.amountMinor())
			.setVerificationSource(source.name())
			.setVerifiedAt(now)
			.setNextCheckAt(null));
		tally.count(Payments.TALLY, "purpose", payment.getPurpose(), "outcome", status.name());
		if (right) {
			receiver.received(new ReceivedPayment(payment.getId(), Purpose.valueOf(payment.getPurpose()),
					payment.getPayerUserId(), payment.getSubjectId(), expected, fee, Provider.valueOf(payment.getProvider()),
					store.targets(payment.getId())));
			return;
		}
		log.error("Payment {} needs a look: {} confirmed another amount than was asked for", payment.getId(),
				payment.getProvider());
		store.insert(new ReconciliationExceptionsRecord().setId(Ids.newId())
			.setExceptionType("AMOUNT_MISMATCH")
			.setProvider(payment.getProvider())
			.setReference(payment.getReference())
			.setPaymentIntentId(payment.getId())
			.setStatus("OPEN")
			.setCreatedAt(now));
	}

	/** Not paid, or not yet. The provider is asked again whatever it said, because people can pay late or try again. */
	private void goOn(PaymentIntentsRecord payment, Outcome outcome) {
		Instant now = now();
		Status before = Status.valueOf(payment.getStatus());
		Status after = before;
		if (before.isLive()) {
			after = switch (outcome) {
				case FAILED -> Status.FAILED;
				case CANCELLED -> Status.CANCELLED;
				case EXPIRED -> Status.EXPIRED;
				// An instance died while it was starting: nobody has seen a page to pay on.
				default -> before == Status.CREATED ? Status.FAILED
						: now.isBefore(payment.getExpiresAt()) ? before : Status.EXPIRED;
			};
		}
		PaymentIntentsRecord change = new PaymentIntentsRecord().setId(payment.getId()).setStatus(after.name());
		// A webhook that came during the check is not forgotten.
		if (!payment.getNotified()) {
			change.setNextCheckAt(next(payment.getCreatedAt(), payment.getExpiresAt(), now));
		}
		store.update(change);
		if (after != before) {
			tally.count(Payments.TALLY, "purpose", payment.getPurpose(), "outcome", after.name());
		}
	}

	/**
	 * Often at first, then less and less, and once at the moment when the time to pay is over: whoever waits for the
	 * money decides then. @return {@code null} when it was asked about long enough
	 */
	Instant next(Instant createdAt, Instant expiresAt, Instant now) {
		Instant end = createdAt.plus(properties.checkUntil());
		if (!now.isBefore(end)) {
			return null;
		}
		Duration pause = Duration.between(createdAt, now).dividedBy(2);
		if (pause.compareTo(properties.firstCheckAfter()) < 0) {
			pause = properties.firstCheckAfter();
		}
		if (pause.compareTo(properties.longestPause()) > 0) {
			pause = properties.longestPause();
		}
		Instant next = now.plus(pause).truncatedTo(ChronoUnit.MICROS);
		if (now.isBefore(expiresAt) && next.isAfter(expiresAt)) {
			next = expiresAt;
		}
		return next.isBefore(end) ? next : end;
	}

	private Instant now() {
		return clock.instant().truncatedTo(ChronoUnit.MICROS);
	}

}
