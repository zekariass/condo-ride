package com.condoride.api.payment.application;

import java.net.URI;
import java.time.Instant;
import java.util.Optional;
import java.util.Set;
import java.util.function.UnaryOperator;

import com.condoride.api.payment.application.PaymentCodes.Method;
import com.condoride.api.payment.application.PaymentCodes.Provider;
import com.condoride.api.platform.money.Money;

/**
 * A company that collects money for Condo Ride (payments document §4). What is peculiar to one stays in its adapter,
 * also its timeouts: a call must end within {@code condoride.payments.lease}. Refunds and payouts are added with the
 * first adapter that can do them.
 */
public interface PaymentProvider {

	Provider code();

	Set<Method> methods();

	/**
	 * Opens the provider's page on which the person pays.
	 *
	 * @throws ProviderRefusedException nothing was opened, and trying again does not help
	 * @throws ProviderUnavailableException the provider could not be reached, or it is not known what it did
	 */
	Checkout startCheckout(CheckoutRequest request);

	/**
	 * What became of the payment. Only this answer counts, never what a webhook or a page says.
	 *
	 * @throws ProviderUnavailableException when there is no answer
	 */
	Verification verify(Lookup payment);

	/**
	 * Reads a webhook and checks the signature, if the provider signs.
	 *
	 * @param header value of a header by name, or {@code null}
	 * @return empty when it is not from the provider, or not about a payment
	 */
	Optional<Notification> read(UnaryOperator<String> header, byte[] body);

	/** @param reference ours, unique */
	record CheckoutRequest(String reference, Money amount, Method method, Instant expiresAt, URI returnUrl) {
	}

	/** @param providerReference its own number for the payment, or {@code null} */
	record Checkout(URI url, String providerReference) {
	}

	record Lookup(String reference, String providerReference) {
	}

	/**
	 * @param amount what was paid, before the fee; required when it succeeded
	 * @param fee what the provider keeps of it, or {@code null} when it does not say
	 */
	record Verification(Outcome outcome, Money amount, Money fee) {

		public static Verification of(Outcome outcome) {
			return new Verification(outcome, null, null);
		}

	}

	/** UNKNOWN: the provider has never heard of the payment, or the person has not begun to pay. */
	enum Outcome {

		SUCCEEDED, PENDING, FAILED, CANCELLED, EXPIRED, UNKNOWN

	}

	/** @param signed the signature was right; {@code false} for a provider that does not sign */
	record Notification(String eventType, String reference, String status, boolean signed) {
	}

	class ProviderUnavailableException extends RuntimeException {

		/** @param message without anything about the person or the payment: it is logged */
		public ProviderUnavailableException(String message) {
			super(message);
		}

	}

	class ProviderRefusedException extends RuntimeException {

		/** @param message as in {@link ProviderUnavailableException} */
		public ProviderRefusedException(String message) {
			super(message);
		}

	}

}
