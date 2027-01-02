package com.condoride.api.payment.application;

import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.Clock;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.HexFormat;
import java.util.List;
import java.util.Locale;
import java.util.Optional;
import java.util.UUID;
import java.util.function.UnaryOperator;

import com.condoride.api.payment.application.PaymentProvider.Notification;
import com.condoride.api.payment.infrastructure.PaymentStore;
import com.condoride.api.platform.crypto.FieldCipher;
import com.condoride.api.platform.id.Ids;
import com.condoride.api.platform.metrics.Tally;
import com.condoride.api.platform.ratelimit.RateLimiter;
import com.condoride.api.platform.web.problem.ApiException;
import com.condoride.api.platform.web.problem.ErrorCode;
import com.condoride.jooq.payment.tables.records.ProviderEventsRecord;
import com.condoride.jooq.payment.tables.records.ReconciliationExceptionsRecord;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * What providers tell us by themselves (payments document §5). It only makes the next check come at once: whether money
 * arrived is decided by asking the provider ({@link PaymentChecks}), so a made-up webhook can do no harm.
 */
@Service
public class PaymentWebhooks {

	static final String TALLY = "condoride.payment.webhooks";

	private static final Logger log = LoggerFactory.getLogger(PaymentWebhooks.class);

	private static final int LONGEST = 100;

	private final List<PaymentProvider> providers;

	private final PaymentStore store;

	private final PaymentChecks checks;

	private final PaymentsProperties properties;

	private final RateLimiter rateLimiter;

	private final FieldCipher cipher;

	private final TransactionTemplate tx;

	private final Clock clock;

	private final Tally tally;

	PaymentWebhooks(List<PaymentProvider> providers, PaymentStore store, PaymentChecks checks,
			PaymentsProperties properties, RateLimiter rateLimiter, FieldCipher cipher, TransactionTemplate tx, Clock clock,
			Tally tally) {
		this.providers = providers;
		this.store = store;
		this.checks = checks;
		this.properties = properties;
		this.rateLimiter = rateLimiter;
		this.cipher = cipher;
		this.tx = tx;
		this.clock = clock;
		this.tally = tally;
	}

	/**
	 * @param name of the provider as in the address, in lower case
	 * @param clientAddress only to count, never stored
	 */
	public void receive(String name, String clientAddress, UnaryOperator<String> header, byte[] body) {
		PaymentProvider provider = providers.stream()
			.filter(one -> one.code().name().toLowerCase(Locale.ROOT).equals(name))
			.findFirst()
			.orElseThrow(() -> new ApiException(ErrorCode.NOT_FOUND));
		rateLimiter.hit("payments:webhook:" + cipher.keyedHash(RateLimiter.ipBucket(clientAddress), "payment.webhook"),
				properties.webhooksPerAddress());
		Optional<Notification> read = provider.read(header, body);
		if (read.isEmpty()) {
			tally.count(TALLY, "provider", provider.code().name(), "outcome", "refused");
			log.warn("A webhook for {} was refused: not signed rightly, or not about a payment", provider.code());
			throw new ApiException(ErrorCode.UNAUTHENTICATED);
		}
		UUID paymentId = tx.execute(status -> store(provider, read.get(), body));
		tally.count(TALLY, "provider", provider.code().name(), "outcome", paymentId == null ? "unknown" : "accepted");
		if (paymentId != null) {
			checks.soon(paymentId);
		}
	}

	/** @return the payment it is about, or {@code null} */
	private UUID store(PaymentProvider provider, Notification notification, byte[] body) {
		Instant now = clock.instant().truncatedTo(ChronoUnit.MICROS);
		String code = provider.code().name();
		String reference = shortened(notification.reference());
		UUID paymentId = store.notified(code, reference, now).orElse(null);
		if (paymentId == null && !notification.signed()) {
			// Anybody can send this, so nothing is kept of it.
			return null;
		}
		store.insert(new ProviderEventsRecord().setId(Ids.newId())
			.setProvider(code)
			.setDedupeKey(sha256(body))
			.setEventType(shortened(notification.eventType()))
			.setReference(reference)
			.setStatus(shortened(notification.status()))
			.setAuthenticated(notification.signed())
			.setKnown(paymentId != null)
			.setReceivedAt(now));
		if (paymentId == null && store.insert(new ReconciliationExceptionsRecord().setId(Ids.newId())
			.setExceptionType("UNKNOWN_REFERENCE")
			.setProvider(code)
			.setReference(reference)
			.setStatus("OPEN")
			.setCreatedAt(now))) {
			log.error("{} told us about a payment that we do not know; see payment.reconciliation_exceptions", code);
		}
		return paymentId;
	}

	private static String shortened(String text) {
		return text == null || text.length() <= LONGEST ? text : text.substring(0, LONGEST);
	}

	private static String sha256(byte[] body) {
		try {
			return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(body));
		}
		catch (NoSuchAlgorithmException ex) {
			throw new IllegalStateException(ex);
		}
	}

}
