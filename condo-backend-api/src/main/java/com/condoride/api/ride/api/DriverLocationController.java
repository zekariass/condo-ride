package com.condoride.api.ride.api;

import com.condoride.api.platform.security.CurrentUser;
import com.condoride.api.ride.application.DriverLocations;
import com.condoride.api.ride.application.LocationCommands.LocationBatch;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;

import org.springframework.http.HttpStatus;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

/** Positions of the driver's phone (API specification §2.5). Repeating a batch is harmless, so it needs no key. */
@Tag(name = "Driver rides")
@RestController
@PreAuthorize("hasRole('DRIVER')")
class DriverLocationController {

	private final DriverLocations locations;

	DriverLocationController(DriverLocations locations) {
		this.locations = locations;
	}

	@Operation(operationId = "reportLocations",
			summary = "Positions while one of my rides is READY_TO_DEPART or IN_PROGRESS; unusable points are ignored")
	@PostMapping("/v1/driver/locations")
	@ResponseStatus(HttpStatus.NO_CONTENT)
	void report(@Valid @RequestBody LocationBatch batch) {
		locations.report(CurrentUser.id(), batch);
	}

}
