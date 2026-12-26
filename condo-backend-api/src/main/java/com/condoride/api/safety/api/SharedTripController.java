package com.condoride.api.safety.api;

import com.condoride.api.safety.application.SharedTrips;
import com.condoride.api.safety.application.TripShareViews.SharedTrip;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.security.SecurityRequirements;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.servlet.http.HttpServletRequest;

import org.springframework.http.CacheControl;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RestController;

/** What the page behind a share link shows (API specification §2.7). Public: the token is the permission. */
@Tag(name = "Public")
@RestController
class SharedTripController {

	private final SharedTrips trips;

	SharedTripController(SharedTrips trips) {
		this.trips = trips;
	}

	@Operation(operationId = "getSharedTrip",
			summary = "A shared trip as it is now; NOT_FOUND when the link has ended or never was")
	@SecurityRequirements
	@GetMapping("/public/v1/trip-shares/{token}")
	ResponseEntity<SharedTrip> get(@PathVariable String token, HttpServletRequest request) {
		return ResponseEntity.ok()
			.cacheControl(CacheControl.noStore())
			.header("X-Robots-Tag", "noindex")
			.body(trips.open(token, request.getRemoteAddr()));
	}

}
