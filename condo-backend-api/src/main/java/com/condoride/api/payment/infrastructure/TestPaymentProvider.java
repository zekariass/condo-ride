package com.condoride.api.payment.infrastructure;

import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.HexFormat;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.UnaryOperator;

import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;

import com.condoride.api.payment.application.PaymentCodes.Provider;
import com.condoride.api.payment.application.PaymentProvider;
import com.condoride.api.platform.money.Money;
import tools.jackson.core.JacksonException;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/**
 * Local development and tests only ({@link TestPaymentProviders}): plays ArifPay or Chapa without any money, in memory.
 * What a payment becomes is chosen on its page ({@link TestPaymentPageController}) or by a test. Chapa signs its
 * webhooks, ArifPay does not.
 */
public class TestPaymentProvider implements PaymentProvider {

	static final String SIGNATURE = "x-chapa-signature";

	private static final String SECRET = "test-only-webhook-secret";

	private final Map<String, Played> payments = new ConcurrentHashMap<>();

	private final Provider provider;

	private final String page;

	private final JsonMapper json;

	private volatile RuntimeException trouble;

	TestPaymentProvider(Provider provider, String page, JsonMapper json) {
		this.provider = provider;
		this.page = page;
		this.json = json;
	}

	@Override
	public Provider code() {
		return provider;
	}

	@Override
	public Checkout startCheckout(CheckoutRequest request) {
		refuseIfInTrouble();
		payments.put(request.reference(),
				new Played(request.amount(), request.returnUrl(), Verification.of(Outcome.PENDING)));
		return new Checkout(URI.create(page + "?reference=" + request.reference()), "test-" + request.reference());
	}

	@Override
	public Verification verify(Lookup payment) {
		refuseIfInTrouble();
		Played played = payments.get(payment.reference());
		return played == null ? Verification.of(Outcome.UNKNOWN) : played.answer();
	}

	@Override
	public Optional<Notification> read(UnaryOperator<String> header, byte[] body) {
		boolean signs = provider == Provider.CHAPA;
		if (signs && !isSigned(header.apply(SIGNATURE), body)) {
			return Optional.empty();
		}
		try {
			JsonNode event = json.readTree(body);
			String reference = event.path(signs ? "tx_ref" : "nonce").asString("");
			return reference.isEmpty() ? Optional.empty()
					: Optional.of(new Notification(event.path("event").asString(null), reference,
							event.path(signs ? "status" : "transactionStatus").asString(null), signs));
		}
		catch (JacksonException ex) {
			return Optional.empty();
		}
	}

	private static boolean isSigned(String signature, byte[] body) {
		return signature != null && MessageDigest.isEqual(signature.getBytes(StandardCharsets.UTF_8),
				sign(body).getBytes(StandardCharsets.UTF_8));
	}

	/** Paid in full; 2% stay with the provider. */
	public void pay(String reference) {
		payments.computeIfPresent(reference, (key, played) -> played
			.becomes(new Verification(Outcome.SUCCEEDED, played.amount(), played.amount().basisPoints(200))));
	}

	public void answer(String reference, Verification answer) {
		payments.computeIfPresent(reference, (key, played) -> played.becomes(answer));
	}

	Optional<Played> find(String reference) {
		return Optional.ofNullable(payments.get(reference));
	}

	/** Every call fails with this until it is {@code null} again. */
	public void trouble(RuntimeException trouble) {
		this.trouble = trouble;
	}

	public static String sign(byte[] body) {
		try {
			Mac mac = Mac.getInstance("HmacSHA256");
			mac.init(new SecretKeySpec(SECRET.getBytes(StandardCharsets.UTF_8), "HmacSHA256"));
			return HexFormat.of().formatHex(mac.doFinal(body));
		}
		catch (java.security.GeneralSecurityException ex) {
			throw new IllegalStateException(ex);
		}
	}

	private void refuseIfInTrouble() {
		RuntimeException now = trouble;
		if (now != null) {
			throw now;
		}
	}

	record Played(Money amount, URI returnUrl, Verification answer) {

		Played becomes(Verification next) {
			return new Played(amount, returnUrl, next);
		}

	}

}
