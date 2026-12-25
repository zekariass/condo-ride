package com.condoride.api.platform.realtime;

import java.util.UUID;

/**
 * Messages to connected phones over WebSocket (API specification §3.12). They are hints: a phone that misses one reads
 * the same from the REST resource. Inside a transaction a message is sent after the commit, and never when it rolls
 * back. Sending never fails the caller. Payloads hold ids, codes, times and positions; never names, PINs or QR codes.
 */
public interface Realtime {

	/** To everybody who follows the ride: {@code /topic/rides/{rideId}/{channel}}. */
	void toRide(UUID rideId, RideChannel channel, Object payload);

	/** To one person's devices: {@code /user/queue/{queue}}. */
	void toUser(UUID userId, UserQueue queue, Object payload);

	enum RideChannel {

		LOCATION, STATUS

	}

	enum UserQueue {

		BOOKINGS, EN_ROUTE_REQUESTS

	}

}
