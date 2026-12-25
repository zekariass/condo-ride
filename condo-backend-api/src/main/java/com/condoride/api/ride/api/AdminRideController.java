package com.condoride.api.ride.api;

import java.time.Instant;
import java.util.UUID;

import com.condoride.api.platform.web.paging.CursorPage;
import com.condoride.api.ride.application.LiveRides;
import com.condoride.api.ride.application.LiveViews.AdminLiveRides;
import com.condoride.api.ride.application.LiveViews.AdminRide;
import com.condoride.api.ride.application.RideStatus;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;

import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.format.annotation.DateTimeFormat.ISO;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/** Rides for operations, read only and without passenger data (API specification §2.9.6). */
@Tag(name = "Admin: rides")
@RestController
@RequestMapping("/admin/v1/rides")
@PreAuthorize("hasAnyRole('PLATFORM_ADMIN','OPERATIONS_MANAGER')")
class AdminRideController {

	private final LiveRides rides;

	AdminRideController(LiveRides rides) {
		this.rides = rides;
	}

	@Operation(operationId = "adminListRides", summary = "Rides departing from (included) until to (excluded), latest departure first")
	@GetMapping
	CursorPage<AdminRide> list(@RequestParam(required = false) RideStatus status,
			@RequestParam(required = false) UUID routeId,
			@RequestParam(required = false) @DateTimeFormat(iso = ISO.DATE_TIME) Instant from,
			@RequestParam(required = false) @DateTimeFormat(iso = ISO.DATE_TIME) Instant to,
			@RequestParam(required = false) String cursor, @RequestParam(required = false) Integer limit) {
		return rides.list(status, routeId, from, to, cursor, limit);
	}

	@Operation(operationId = "adminListLiveRides",
			summary = "READY_TO_DEPART and IN_PROGRESS rides with position, next stop, delay and what needs attention")
	@GetMapping("/live")
	AdminLiveRides live() {
		return rides.running();
	}

}
