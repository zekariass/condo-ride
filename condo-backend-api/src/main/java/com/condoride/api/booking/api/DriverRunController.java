package com.condoride.api.booking.api;

import java.util.UUID;

import com.condoride.api.booking.application.BlockPickups;
import com.condoride.api.booking.application.DriverRideEvents;
import com.condoride.api.booking.application.DriverRunCommands.CompletionRequest;
import com.condoride.api.booking.application.DriverRunCommands.Rejection;
import com.condoride.api.booking.application.DriverRunCommands.RideEventBatch;
import com.condoride.api.booking.application.DriverRunViews.BlockPickupTerms;
import com.condoride.api.booking.application.DriverRunViews.Completion;
import com.condoride.api.booking.application.DriverRunViews.EventResults;
import com.condoride.api.booking.application.DriverRunViews.JoinDecision;
import com.condoride.api.booking.application.DriverRunViews.JoinRequests;
import com.condoride.api.booking.application.DriverRunViews.Manifest;
import com.condoride.api.booking.application.JoinRequestDesk;
import com.condoride.api.booking.application.Manifests;
import com.condoride.api.booking.application.RideCompletions;
import com.condoride.api.platform.security.CurrentUser;
import com.condoride.api.platform.web.idempotency.Idempotent;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;

import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/** The passengers of a driver's ride, from the manifest to its completion (API specification §2.5, §3.7, §3.8, §3.11). */
@Tag(name = "Driver bookings")
@RestController
@RequestMapping("/v1/driver")
@PreAuthorize("hasRole('DRIVER')")
class DriverRunController {

	private final Manifests manifests;

	private final DriverRideEvents events;

	private final RideCompletions completions;

	private final JoinRequestDesk requests;

	private final BlockPickups blocks;

	DriverRunController(Manifests manifests, DriverRideEvents events, RideCompletions completions,
			JoinRequestDesk requests, BlockPickups blocks) {
		this.manifests = manifests;
		this.events = events;
		this.completions = completions;
		this.requests = requests;
		this.blocks = blocks;
	}

	@Operation(operationId = "getBlockPickupTerms",
			summary = "What collecting passengers at their block means, before a ride offers it")
	@GetMapping("/block-pickup")
	BlockPickupTerms blockPickup() {
		return blocks.forDrivers();
	}

	@Operation(operationId = "getRideManifest",
			summary = "Passengers and stops of my ride, with what is needed to check boarding codes offline")
	@GetMapping("/rides/{id}/manifest")
	Manifest manifest(@PathVariable UUID id) {
		return manifests.manifest(CurrentUser.id(), id);
	}

	@Operation(operationId = "recordRideEvents",
			summary = "Stops, boarding, no-shows, cash and drop-offs, now or from the offline queue; one result per event")
	@PostMapping("/rides/{id}/events")
	EventResults events(@PathVariable UUID id, @Valid @RequestBody RideEventBatch request) {
		return events.apply(CurrentUser.id(), id, request.events());
	}

	@Operation(operationId = "completeMyRide",
			summary = "End the ride; BOOKINGS_UNRESOLVED (409) with bookingIds while a passenger or their cash is open")
	@PostMapping("/rides/{id}/complete")
	@Idempotent
	Completion complete(@PathVariable UUID id, @RequestBody(required = false) CompletionRequest request) {
		return completions.complete(CurrentUser.id(), id, request == null ? null : request.deviceRecordedAt());
	}

	@Operation(operationId = "listJoinRequests", summary = "Passengers who ask to join my ride on its way")
	@GetMapping("/rides/{id}/requests")
	JoinRequests requests(@PathVariable UUID id) {
		return requests.open(CurrentUser.id(), id);
	}

	@Operation(operationId = "acceptJoinRequest",
			summary = "Take the passenger along; PICKUP_NOT_REACHABLE (409) ends a request that came too late")
	@PostMapping("/bookings/{id}/accept")
	@Idempotent
	JoinDecision accept(@PathVariable UUID id) {
		return requests.accept(CurrentUser.id(), id);
	}

	@Operation(operationId = "rejectJoinRequest", summary = "Decline; the passenger is not told the reason")
	@PostMapping("/bookings/{id}/reject")
	@Idempotent
	JoinDecision reject(@PathVariable UUID id, @Valid @RequestBody(required = false) Rejection request) {
		return requests.reject(CurrentUser.id(), id, request == null ? null : request.reason());
	}

}
