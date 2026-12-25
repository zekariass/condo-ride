package com.condoride.api.platform.realtime;

import java.util.UUID;

/** Who may follow a ride, implemented by the ride module: its driver and the passengers holding a seat on it. */
public interface RideTopicAccess {

	boolean mayFollow(UUID rideId, UUID userId);

}
