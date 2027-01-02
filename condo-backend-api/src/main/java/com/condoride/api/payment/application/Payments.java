package com.condoride.api.payment.application;

import java.security.SecureRandom;
import java.time.Clock;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.Collection;
import java.util.EnumMap;
import java.util.HexFormat;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

import com.condoride.api.payment.application.PaymentCodes.Provider;
import com.condoride.api.payment.application.PaymentCodes.Purpose;
import com.condoride.api.payment.application.PaymentCodes.Status;
import com.condoride.api.payment.application.PaymentProvider.Checkout;
import com.condoride.api.payment.application.PaymentProvider.CheckoutRequest;
import com.condoride.api.payment.application.PaymentProvider.ProviderRefusedException;
import com.condoride.api.payment.infrastructure.PaymentStore;
import com.condoride.api.platform.id.Ids;
import com.condoride.api.platform.metrics.Tally;
import com.condoride.api.platform.money.Money;
import com.condoride.api.platform.ratelimit.RateLimiter;
import com.condoride.api.platform.web.problem.ApiException;
import com.condoride.api.platform.web.problem.ErrorCode;
import com.condoride.jooq.payment.tables.records.PaymentIntentsRecord;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * Starts online payments (payments document §5). In two steps, because a provider is never called while the database
 * waits: {@link #open} in the transaction of whoever wants the money, then {@link #begin}.
 */
@Service
public class Payments {

	static final String TALLY = "condoride.payments";

	private static final Logger log = LoggerFactory.getLogger(Payments.class);

	private static final SecureRandom RANDOM = new SecureRandom();

	private final PaymentStore store;

	private final Map<Provider, PaymentProvider> providers = new EnumMap<>(Provider.class);

	private final PaymentChecks checks;

	private final OnlinePayment online;

	private final PaymentsProperties properties;

	private final RateLimiter rateLimiter;

	private final TransactionTemplate tx;

	private final Clock clock;

	private final Tally tally;

	Payments(PaymentStore store, List<PaymentProvider> providers, PaymentChecks checks, OnlinePayment online,
			PaymentsProperties properties,
			RateLimiter rateLimiter, TransactionTemplate tx, Clock clock, Tally tally) {
		this.store = store;
		providers.forEach(provider -> this.providers.put(provider.code(), provider));
		this.checks = checks;
		this.online = online;
		this.properties = properties;
		this.rateLimiter = rateLimiter;
		this.tx = tx;
		this.clock = clock;
		this.tally = tally;
	}

	/**
	 * The caller has locked what {@link PaymentReceiver#lock} locks. Asking again for the same leads to the same payment;
	 * asking for something else gives up the one before. If that is paid after all, the money still counts.
	 *
	 * @return the id for {@link #begin}
	 * @throws ApiException {@code METHOD_UNAVAILABLE}, {@code REQUEST_IN_PROGRESS}, {@code RATE_LIMITED}
	 */
	@Transactional(propagation = Propagation.MANDATORY)
	public UUID open(Wanted wanted) {
		UUID payerId = wanted.payerId();
		Money amount = wanted.amount();
		if (!online.on() || !properties.allows(amount)) {
			throw new ApiException(ErrorCode.METHOD_UNAVAILABLE);
		}
		Instant now = now();
		PaymentIntentsRecord live = store.lockLive(payerId, wanted.purpose().name(), wanted.subjectId()).orElse(null);
		if (live != null) {
			boolean over = !now.isBefore(live.getExpiresAt());
			boolean starting = live.getStatus().equals(Status.CREATED.name());
			if (starting && now.isBefore(live.getCreatedAt().plus(properties.lease()))) {
				throw new ApiException(ErrorCode.REQUEST_IN_PROGRESS);
			}
			if (!starting && !over && live.getAmountMinor() == amount.amountMinor()
					&& store.targets(live.getId()).equals(wanted.targets())) {
				return live.getId();
			}
			end(live, starting ? Status.FAILED : over ? Status.EXPIRED : Status.CANCELLED);
		}
		rateLimiter.hit("payments:" + payerId, properties.startsPerUser());
		UUID id = Ids.newId();
		store.insert(new PaymentIntentsRecord().setId(id)
			.setReference("CR-" + HexFormat.of().formatHex(random()))
			.setPurpose(wanted.purpose().name())
			.setPayerUserId(payerId)
			.setSubjectId(wanted.subjectId())
			.setAmountMinor(amount.amountMinor())
			.setCurrency(amount.currency())
			.setProvider(properties.provider().name())
			.setStatus(Status.CREATED.name())
			.setExpiresAt(wanted.until() == null ? now.plus(properties.checkoutValidFor()) : wanted.until())
			.setCheckedAt(now)
			// Should this instance die before the provider answers, the check finds out what happened.
			.setNextCheckAt(now.plus(properties.lease()))
			.setNotified(false)
			.setCreatedAt(now), wanted.targets());
		return id;
	}

	/**
	 * Opens the provider's page, outside any transaction.
	 *
	 * @throws ApiException {@code METHOD_UNAVAILABLE} when the provider does not want it, {@code PROVIDER_UNAVAILABLE}
	 */
	@Transactional(propagation = Propagation.NEVER)
	public PaymentView begin(UUID id, UUID payerId) {
		PaymentIntentsRecord payment = store.find(id, payerId).orElseThrow();
		if (!payment.getStatus().equals(Status.CREATED.name())) {
			return view(payment);
		}
		Checkout checkout;
		try {
			checkout = providers.get(Provider.valueOf(payment.getProvider()))
				.startCheckout(new CheckoutRequest(payment.getReference(), amount(payment), payment.getExpiresAt(),
						properties.returnUrl()));
		}
		catch (RuntimeException ex) {
			log.warn("{} did not start payment {} ({})", payment.getProvider(), id, ex.getClass().getSimpleName());
			boolean refused = ex instanceof ProviderRefusedException;
			tx.executeWithoutResult(status -> {
				PaymentIntentsRecord current = store.lock(id);
				if (current.getStatus().equals(Status.CREATED.name())) {
					end(current, Status.FAILED);
					// Without an answer the provider may have opened it all the same, so it is asked.
					if (refused) {
						store.update(new PaymentIntentsRecord().setId(id).setNextCheckAt(null));
					}
				}
			});
			throw new ApiException(refused ? ErrorCode.METHOD_UNAVAILABLE : ErrorCode.PROVIDER_UNAVAILABLE);
		}
		return tx.execute(status -> {
			PaymentIntentsRecord current = store.lock(id);
			if (!current.getStatus().equals(Status.CREATED.name())) {
				// It took so long that the payment was given up; do not send anybody to its page.
				throw new ApiException(ErrorCode.PROVIDER_UNAVAILABLE);
			}
			Instant now = now();
			store.update(new PaymentIntentsRecord().setId(id)
				.setStatus(Status.PENDING.name())
				.setCheckoutUrl(checkout.url().toString())
				.setProviderReference(checkout.providerReference())
				.setNextCheckAt(now.plus(properties.firstCheckAfter())));
			return view(store.lock(id));
		});
	}

	/** An app that asks is waiting, so the provider is asked sooner as well. */
	public PaymentView get(UUID id, UUID payerId) {
		PaymentIntentsRecord payment = store.find(id, payerId).orElseThrow(() -> new ApiException(ErrorCode.NOT_FOUND));
		Instant now = now();
		if (payment.getStatus().equals(Status.PENDING.name())
				&& store.hurry(id, now, now.minus(properties.nudgeEvery()))) {
			checks.soon(id);
		}
		return view(payment);
	}

	private void end(PaymentIntentsRecord payment, Status status) {
		store.update(new PaymentIntentsRecord().setId(payment.getId()).setStatus(status.name()));
		tally.count(TALLY, "purpose", payment.getPurpose(), "outcome", status.name());
	}

	private static PaymentView view(PaymentIntentsRecord payment) {
		Status status = Status.valueOf(payment.getStatus());
		return new PaymentView(payment.getId(), Purpose.valueOf(payment.getPurpose()), amount(payment),
				status, status == Status.PENDING ? payment.getCheckoutUrl() : null, payment.getCreatedAt(),
				payment.getExpiresAt());
	}

	static Money amount(PaymentIntentsRecord payment) {
		return new Money(payment.getAmountMinor(), payment.getCurrency());
	}

	private static byte[] random() {
		byte[] bytes = new byte[16];
		RANDOM.nextBytes(bytes);
		return bytes;
	}

	/** Microseconds, as stored. */
	private Instant now() {
		return clock.instant().truncatedTo(ChronoUnit.MICROS);
	}

	/**
	 * @param subjectId the booking to pay for; otherwise {@code null}
	 * @param targets what a driver chose to pay; empty when they did not choose
	 * @param until when it has to be paid, or {@code null} for the usual time
	 */
	public record Wanted(Purpose purpose, UUID payerId, UUID subjectId, Money amount, Set<UUID> targets, Instant until) {

		public static Wanted ofBooking(UUID bookingId, UUID passengerId, Money amount, Instant until) {
			return new Wanted(Purpose.BOOKING, passengerId, bookingId, amount, Set.of(), until);
		}

		public static Wanted ofDriver(Purpose purpose, UUID driverId, Money amount, Collection<UUID> targets) {
			return new Wanted(purpose, driverId, null, amount, Set.copyOf(targets), null);
		}

	}

}
