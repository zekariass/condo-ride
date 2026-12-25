package com.condoride.api.ride.api;

import java.util.UUID;

import com.condoride.api.platform.security.CurrentUser;
import com.condoride.api.ride.application.LiveRides;
import com.condoride.api.ride.application.LiveViews.RideLive;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;

import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RestController;

/** Following a ride by polling, when the WebSocket is not available (API specification §2.3). */
@Tag(name = "Live rides")
@RestController
class RideLiveController {

	private final LiveRides rides;

	RideLiveController(LiveRides rides) {
		this.rides = rides;
	}

	@Operation(operationId = "getRideLive",
			summary = "Position, passed stops and ETAs, for the ride's driver and passengers with a booking on it")
	@GetMapping("/v1/rides/{id}/live")
	RideLive live(@PathVariable UUID id) {
		return rides.live(CurrentUser.id(), id);
	}

}
