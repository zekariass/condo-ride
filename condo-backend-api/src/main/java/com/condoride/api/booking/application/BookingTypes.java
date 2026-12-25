package com.condoride.api.booking.application;

/** Small value lists of the booking API. */
public final class BookingTypes {

	private BookingTypes() {
	}

	/** Only CASH is accepted until digital payments exist (M6). */
	public enum PaymentMethod {

		CASH, GATEWAY, WALLET

	}

	public enum PaymentStatus {

		NOT_REQUIRED, PENDING, PAID, PARTIALLY_REFUNDED, REFUNDED, FAILED

	}

	public enum CashCollectionStatus {

		NOT_APPLICABLE, PENDING, COLLECTED, NOT_COLLECTED, DISPUTED

	}

	/** ADVANCE: booked before the ride started. */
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

	public enum Scope {

		UPCOMING, PAST

	}

}
