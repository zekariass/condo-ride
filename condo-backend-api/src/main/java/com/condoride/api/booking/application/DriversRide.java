package com.condoride.api.booking.application;

import java.util.Optional;
import java.util.UUID;

import com.condoride.api.platform.web.problem.ApiException;
import com.condoride.api.platform.web.problem.ErrorCode;
import com.condoride.api.ride.application.Rides.Ride;

/** Somebody else's ride does not exist for a driver. */
final class DriversRide {

	private DriversRide() {
	}

	static Ride of(Optional<Ride> ride, UUID driverId) {
		return ride.filter(found -> found.driverId().equals(driverId))
			.orElseThrow(() -> new ApiException(ErrorCode.NOT_FOUND));
	}

}
