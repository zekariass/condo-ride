package com.condoride.api.payment.application;

import java.util.Set;
import java.util.UUID;

import com.condoride.api.payment.application.PaymentCodes.Provider;
import com.condoride.api.payment.application.PaymentCodes.Purpose;
import com.condoride.api.platform.money.Money;

/** Implemented by the module that a payment is for: it books the money, once. */
public interface PaymentReceiver {

	Set<Purpose> purposes();

	/**
	 * Takes the locks that {@link #received} and the start of a payment need, before the payment itself is locked. Both
	 * sides use this order, or they would wait for each other.
	 *
	 * @param subjectId as in {@link ReceivedPayment}
	 */
	void lock(UUID payerId, UUID subjectId);

	/** The provider has confirmed the money. In the transaction that marks the payment as succeeded. */
	void received(ReceivedPayment payment);

	/**
	 * @param amount that the person paid; {@code fee} is the part of it that the provider keeps
	 * @param subjectId the booking that it is for; {@code null} for payments of drivers
	 * @param targets what it was for, when a driver chose; otherwise empty
	 */
	record ReceivedPayment(UUID id, Purpose purpose, UUID payerId, UUID subjectId, Money amount, Money fee,
			Provider provider, Set<UUID> targets) {
	}

}
