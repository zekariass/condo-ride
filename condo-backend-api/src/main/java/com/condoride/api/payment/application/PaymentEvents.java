package com.condoride.api.payment.application;

import java.time.Instant;
import java.util.UUID;

import com.condoride.api.payment.application.PaymentCodes.Purpose;

/** Facts about payments for other modules, published in the transaction that makes them true. */
public final class PaymentEvents {

	private PaymentEvents() {
	}

	/**
	 * Somebody has sent the money back.
	 *
	 * @param subjectId what the payment was for, a booking
	 */
	public record RefundSent(UUID eventId, UUID refundId, Purpose purpose, UUID subjectId, long amountMinor,
			String currency, Instant at) {
	}

}
