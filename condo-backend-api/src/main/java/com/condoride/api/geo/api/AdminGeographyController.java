package com.condoride.api.geo.api;

import java.util.List;
import java.util.UUID;

import com.condoride.api.geo.application.CommunityService;
import com.condoride.api.geo.application.CommunityView;
import com.condoride.api.geo.application.GeoCommands.AliasInput;
import com.condoride.api.geo.application.GeoCommands.CommunityChanges;
import com.condoride.api.geo.application.GeoCommands.ComplianceCheck;
import com.condoride.api.geo.application.GeoCommands.NewCommunity;
import com.condoride.api.geo.application.GeoCommands.NewPickupZone;
import com.condoride.api.geo.application.GeoCommands.NewPlace;
import com.condoride.api.geo.application.GeoCommands.PickupZoneChanges;
import com.condoride.api.geo.application.GeoCommands.PlaceChanges;
import com.condoride.api.geo.application.GeoCommands.ZonePlaces;
import com.condoride.api.geo.application.PickupZoneService;
import com.condoride.api.geo.application.PickupZoneView;
import com.condoride.api.geo.application.PlaceService;
import com.condoride.api.geo.application.PlaceView;
import com.condoride.api.geo.domain.GeoTypes.PlaceStatus;
import com.condoride.api.geo.domain.GeoTypes.PlaceType;
import com.condoride.api.platform.web.paging.CursorPage;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

import org.springframework.http.HttpStatus;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

/**
 * Admin CRUD for communities, places and pickup zones (API specification §2.9). Every mutation is audited in
 * {@code admin.audit_logs} with before/after views.
 */
@Tag(name = "Admin: geography")
@RestController
@RequestMapping("/admin/v1")
@PreAuthorize(StaffActor.GEO_ADMIN)
class AdminGeographyController {

	private final CommunityService communities;

	private final PlaceService places;

	private final PickupZoneService zones;

	AdminGeographyController(CommunityService communities, PlaceService places, PickupZoneService zones) {
		this.communities = communities;
		this.places = places;
		this.zones = zones;
	}

	// ------------------------------------------------------------------------------------------- communities

	@Operation(operationId = "adminListCommunities", summary = "All communities, every status")
	@GetMapping("/communities")
	@PreAuthorize(StaffActor.DEMAND_READER)
	List<CommunityView> listCommunities() {
		return communities.listAll();
	}

	@Operation(operationId = "adminCreateCommunity", summary = "Create a community (default PLANNED, OPEN)")
	@PostMapping("/communities")
	@ResponseStatus(HttpStatus.CREATED)
	CommunityView createCommunity(@Valid @RequestBody NewCommunity request) {
		return communities.create(StaffActor.current(), request);
	}

	@Operation(operationId = "adminUpdateCommunity", summary = "Change a community; absent fields stay as they are")
	@PatchMapping("/communities/{id}")
	CommunityView updateCommunity(@PathVariable UUID id, @Valid @RequestBody CommunityChanges changes) {
		return communities.update(StaffActor.current(), id, changes);
	}

	// ------------------------------------------------------------------------------------------- places

	@Operation(operationId = "adminListPlaces", summary = "Places by English name, cursor-paged")
	@GetMapping("/places")
	CursorPage<PlaceView> listPlaces(@RequestParam(required = false) @Size(max = 100) String query,
			@RequestParam(required = false) PlaceType type, @RequestParam(required = false) UUID communityId,
			@RequestParam(required = false) PlaceStatus status, @RequestParam(required = false) String cursor,
			@RequestParam(required = false) @Min(1) @Max(100) Integer limit) {
		return places.page(query, type, communityId, status, cursor, limit);
	}

	@Operation(operationId = "adminGetPlace", summary = "One place with its aliases")
	@GetMapping("/places/{id}")
	PlaceView getPlace(@PathVariable UUID id) {
		return places.get(id);
	}

	@Operation(operationId = "adminCreatePlace",
			summary = "Create a place; pickupAllowed must stay false until the compliance check has passed")
	@PostMapping("/places")
	@ResponseStatus(HttpStatus.CREATED)
	PlaceView createPlace(@Valid @RequestBody NewPlace request) {
		return places.create(StaffActor.current(), request);
	}

	@Operation(operationId = "adminUpdatePlace", summary = "Change a place; absent fields stay as they are")
	@PatchMapping("/places/{id}")
	PlaceView updatePlace(@PathVariable UUID id, @Valid @RequestBody PlaceChanges changes) {
		return places.update(StaffActor.current(), id, changes);
	}

	@Operation(operationId = "adminReplacePlaceAliases", summary = "Replace the place's aliases with this set")
	@PutMapping("/places/{id}/aliases")
	PlaceView replaceAliases(@PathVariable UUID id,
			@RequestBody @NotNull @Size(max = 30) List<@NotNull @Valid AliasInput> aliases) {
		return places.replaceAliases(StaffActor.current(), id, aliases);
	}

	@Operation(operationId = "adminCheckPlaceCompliance",
			summary = "Record the stop compliance check (REG-04), after which the place may allow pickup")
	@PostMapping("/places/{id}/compliance-check")
	PlaceView checkCompliance(@PathVariable UUID id, @Valid @RequestBody(required = false) ComplianceCheck request) {
		return places.checkCompliance(StaffActor.current(), id, request == null ? null : request.note());
	}

	// ------------------------------------------------------------------------------------------- pickup zones

	@Operation(operationId = "adminListPickupZones", summary = "Pickup zones")
	@GetMapping("/pickup-zones")
	List<PickupZoneView> listZones(@RequestParam(required = false) UUID communityId,
			@RequestParam(required = false) PlaceStatus status) {
		return zones.list(communityId, status);
	}

	@Operation(operationId = "adminCreatePickupZone", summary = "Create a pickup zone")
	@PostMapping("/pickup-zones")
	@ResponseStatus(HttpStatus.CREATED)
	PickupZoneView createZone(@Valid @RequestBody NewPickupZone request) {
		return zones.create(StaffActor.current(), request);
	}

	@Operation(operationId = "adminUpdatePickupZone", summary = "Change a pickup zone")
	@PatchMapping("/pickup-zones/{id}")
	PickupZoneView updateZone(@PathVariable UUID id, @Valid @RequestBody PickupZoneChanges changes) {
		return zones.update(StaffActor.current(), id, changes);
	}

	@Operation(operationId = "adminReplacePickupZonePlaces", summary = "Replace the places of a pickup zone")
	@PutMapping("/pickup-zones/{id}/places")
	PickupZoneView replaceZonePlaces(@PathVariable UUID id, @Valid @RequestBody ZonePlaces request) {
		return zones.replacePlaces(StaffActor.current(), id, request.placeIds());
	}

}
