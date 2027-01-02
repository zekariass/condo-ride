package com.condoride.api.booking.application;

/** Small value lists of the booking API. */
public final class BookingTypes {

	private BookingTypes() {
	}

	/** GATEWAY: online, with the provider of the platform. WALLET is not accepted yet. */
	public enum PaymentMethod {

		CASH, GATEWAY, WALLET

	}

	public enum PaymentStatus {

		NOT_REQUIRED, PENDING, PAID, PARTIALLY_REFUNDED, REFUNDED, FAILED

	}

	public enum CashCollectionStatus {

		NOT_APPLICABLE, PENDING, COLLECTED, NOT_COLLECTED, DISPUTED

	}

	/** ADVANCE: booked before the ride started. EN_ROUTE: asked to join afterwards, and accepted by the driver. */
	public enum ParticipationType {

		ADVANCE, EN_ROUTE

	}

	/** Where the passenger found the ride. */
	public enum Source {

		BROWSE, SMART_SEARCH, ROUTE_ALERT

	}

	public enum CancelledBy {

		PASSENGER, DRIVER, SYSTEM, STAFF

	}

	/** How the driver checked who gets on. MANUAL: by name, without a code. */
	public enum BoardingMethod {

		PIN, QR, MANUAL

	}

	public enum Scope {

		UPCOMING, PAST

	}

}
