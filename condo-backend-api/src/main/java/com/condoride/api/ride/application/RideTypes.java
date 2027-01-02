package com.condoride.api.ride.application;

/** Small value lists of the ride API. */
public final class RideTypes {

	private RideTypes() {
	}

	/** GATEWAY: online, with the provider of the platform. */
	public enum PaymentMethod {

		CASH, GATEWAY

	}

	public enum DepartureCommitment {

		GUARANTEED, CONDITIONAL

	}

	/** ENDED is final. */
	public enum ScheduleStatus {

		ACTIVE, PAUSED, ENDED

	}

	public enum Scope {

		UPCOMING, PAST

	}

}
