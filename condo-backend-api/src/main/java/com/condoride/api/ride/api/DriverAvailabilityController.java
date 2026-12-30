package com.condoride.api.ride.api;

import com.condoride.api.platform.security.CurrentUser;
import com.condoride.api.ride.application.DriverAvailability;
import com.condoride.api.ride.application.DriverAvailability.Availability;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;

import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/** The driver's online switch (API specification §2.5). Setting it twice is harmless, so it needs no key. */
@Tag(name = "Driver rides")
@RestController
@RequestMapping("/v1/driver/availability")
@PreAuthorize("hasRole('DRIVER')")
class DriverAvailabilityController {

	private final DriverAvailability availability;

	DriverAvailabilityController(DriverAvailability availability) {
		this.availability = availability;
	}

	@Operation(operationId = "getMyAvailability", summary = "Whether passengers may ask to join my rides on their way")
	@GetMapping
	Availability get() {
		return availability.of(CurrentUser.id());
	}

	@Operation(operationId = "setMyAvailability",
			summary = "Go online or offline; offline, only new requests to join on the way stop")
	@PutMapping
	Availability set(@Valid @RequestBody Availability request) {
		return availability.change(CurrentUser.id(), request.online());
	}

}
