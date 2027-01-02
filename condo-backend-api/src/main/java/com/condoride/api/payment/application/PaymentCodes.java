package com.condoride.api.payment.application;

import io.swagger.v3.oas.annotations.media.Schema;

/** The codes of a payment, as stored and as the apps see them. */
public final class PaymentCodes {

	private PaymentCodes() {
	}

	@Schema(name = "OnlinePaymentMethod", enumAsRef = true)
	public enum Method {

		TELEBIRR, CBE_BIRR

	}

	public enum Provider {

		CHAPA, ARIFPAY

	}

	@Schema(name = "PaymentPurpose", enumAsRef = true)
	public enum Purpose {

		/** A driver adds to the prepaid balance. */
		DRIVER_DEPOSIT,
		/** A driver pays the commission of cash rides. */
		DRIVER_SETTLEMENT

	}

	/** Technical design §8.4. Money can still arrive after FAILED, EXPIRED and CANCELLED, and then it counts. */
	@Schema(name = "OnlinePaymentStatus", enumAsRef = true)
	public enum Status {

		/** The provider has not answered yet, so nobody can pay. */
		CREATED,
		/** The person can pay, or has paid and the provider has not confirmed it yet. */
		PENDING, SUCCEEDED, FAILED, EXPIRED,
		/** The person started another payment instead. */
		CANCELLED,
		/** The provider confirmed another amount: somebody has to look into it. */
		UNDER_REVIEW;

		public boolean isLive() {
			return this == CREATED || this == PENDING;
		}

		/** Nothing that the provider says changes it any more. */
		boolean isFinal() {
			return this == SUCCEEDED || this == UNDER_REVIEW;
		}

	}

	/** How we learned that a payment ended. */
	enum Source {

		WEBHOOK, POLL

	}

}
