package com.condoride.api.ride.application;

/** Small value lists of the ride API. */
public final class RideTypes {

	private RideTypes() {
	}

	/** Only CASH is accepted until gateway payments exist (M6). */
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
