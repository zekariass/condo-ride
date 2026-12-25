package com.condoride.api.ride.application;

import java.util.EnumSet;
import java.util.Set;

/** Ride lifecycle (technical design §8.1). */
public enum RideStatus {

	DRAFT, PUBLISHED, READY_TO_DEPART, IN_PROGRESS, COMPLETED, CANCELLED, NOT_OPERATED;

	/** Published, and not started: the driver, operations or the system may still cancel. */
	public static final Set<RideStatus> NOT_STARTED = Set.copyOf(EnumSet.of(PUBLISHED, READY_TO_DEPART));

	/** Occupies the driver and the vehicle. */
	public static final Set<RideStatus> ACTIVE = Set.copyOf(EnumSet.of(PUBLISHED, READY_TO_DEPART, IN_PROGRESS));

}
