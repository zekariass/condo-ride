package com.condoride.api.payment.application;

import io.swagger.v3.oas.annotations.media.Schema;

/** The codes of a payment, as stored and as the apps see them. */
public final class PaymentCodes {

	private PaymentCodes() {
	}

	public enum Provider {

		CHAPA, ARIFPAY

	}

	@Schema(name = "PaymentPurpose", enumAsRef = true)
	public enum Purpose {

		/** A passenger pays for a seat. */
		BOOKING,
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

	/** Why money goes back to the person who paid it. */
	public enum RefundReason {

		/** The seat had been given up, and was taken by somebody else. */
		PAID_TOO_LATE, PAID_TWICE, PASSENGER_CANCELLED,
		/** Also when it did not take place. */
		RIDE_CANCELLED,
		/** The passenger had cancelled late, and then the ride did not take place. */
		LATE_FEE_RETURNED

	}

	enum RefundStatus {

		/** Somebody has to send the money. */
		MANUAL_PENDING, SUCCEEDED

	}

	/** How we learned that a payment ended. */
	enum Source {

		WEBHOOK, POLL

	}

}
