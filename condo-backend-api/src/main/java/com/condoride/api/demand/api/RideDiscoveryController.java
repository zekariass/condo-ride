package com.condoride.api.demand.api;

import java.time.LocalDate;
import java.util.List;
import java.util.UUID;

import com.condoride.api.demand.application.DemandViews.RoutePeak;
import com.condoride.api.demand.application.DemandViews.UsualRide;
import com.condoride.api.demand.application.DiscoveryViews.Departure;
import com.condoride.api.demand.application.DiscoveryViews.PassengerStop;
import com.condoride.api.demand.application.DiscoveryViews.RideDetails;
import com.condoride.api.demand.application.DiscoveryViews.SearchPage;
import com.condoride.api.demand.application.PeakReads;
import com.condoride.api.demand.application.RideReads;
import com.condoride.api.demand.application.RideSearches;
import com.condoride.api.demand.application.SearchCommands.SearchRequest;
import com.condoride.api.demand.application.SearchCommands.SmartSearchRequest;
import com.condoride.api.demand.application.UsualRides;
import com.condoride.api.platform.security.CurrentUser;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;

import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/** Finding a ride (API specification §2.2, §2.3, §3.2, §3.3). */
@Tag(name = "Ride discovery")
@RestController
@RequestMapping("/v1")
@PreAuthorize("hasRole('PASSENGER')")
class RideDiscoveryController {

	private final RideSearches searches;

	private final RideReads rides;

	private final PeakReads peaks;

	private final UsualRides usualRides;

	RideDiscoveryController(RideSearches searches, RideReads rides, PeakReads peaks, UsualRides usualRides) {
		this.searches = searches;
		this.rides = rides;
		this.peaks = peaks;
		this.usualRides = usualRides;
	}

	@Operation(operationId = "searchRides",
			summary = "Bookable rides from near the origin to near the destination, best match first")
	@PostMapping("/rides/search")
	SearchPage search(@Valid @RequestBody SearchRequest request) {
		return searches.search(CurrentUser.id(), request);
	}

	@Operation(operationId = "smartSearchRides",
			summary = "The rides of searchRides without a tab, with what speaks for and against each of them")
	@PostMapping("/rides/smart-search")
	SearchPage smartSearch(@Valid @RequestBody SmartSearchRequest request) {
		return searches.smartSearch(CurrentUser.id(), request);
	}

	@Operation(operationId = "repeatSmartSearch", summary = "The same smart search again, as a new one")
	@GetMapping("/rides/smart-search/{searchId}")
	SearchPage smartSearchAgain(@PathVariable UUID searchId, @RequestParam(defaultValue = "20") @Min(1) @Max(50) int limit,
			@Parameter(description = "nextCursor of an answer of this endpoint, with the searchId of that answer: "
					+ "returns its next page instead") @RequestParam(required = false) String cursor) {
		return searches.smartSearchAgain(CurrentUser.id(), searchId, limit, cursor);
	}

	@Operation(operationId = "getRide", summary = "A ride for one section and number of seats, before booking")
	@GetMapping("/rides/{rideId}")
	RideDetails ride(@PathVariable UUID rideId,
			@Parameter(description = "Default: the first pickup") @RequestParam(required = false) UUID pickupPlaceId,
			@Parameter(description = "Default: the last drop-off") @RequestParam(required = false) UUID dropoffPlaceId,
			@RequestParam(defaultValue = "1") @Min(1) @Max(60) int seats) {
		return rides.details(CurrentUser.id(), rideId, pickupPlaceId, dropoffPlaceId, seats);
	}

	@Operation(operationId = "listRideStops", summary = "Stops of a ride in order, with planned times and free seats")
	@GetMapping("/rides/{rideId}/stops")
	List<PassengerStop> stops(@PathVariable UUID rideId) {
		return rides.stops(CurrentUser.id(), rideId);
	}

	@Operation(operationId = "getRouteTimeline", summary = "Departures of an active route that can be booked, soonest first")
	@GetMapping("/routes/{id}/timeline")
	List<Departure> timeline(@PathVariable UUID id,
			@Parameter(description = "First day, in Addis Ababa; default today") @RequestParam(
					required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate from,
			@RequestParam(defaultValue = "2") @Min(1) @Max(7) int days) {
		return rides.timeline(CurrentUser.id(), id, from, days);
	}

	@Operation(operationId = "getRoutePeak",
			summary = "The peak hours of an active route that are going on or come next, today or tomorrow")
	@GetMapping("/routes/{id}/peak")
	RoutePeak peak(@PathVariable UUID id) {
		return peaks.next(CurrentUser.id(), id);
	}

	@Operation(operationId = "getUsualRide",
			summary = "A ride like the caller's last ones, on the next day that fits; books nothing")
	@GetMapping("/me/usual-ride")
	UsualRide usualRide() {
		return usualRides.next(CurrentUser.id());
	}

}
