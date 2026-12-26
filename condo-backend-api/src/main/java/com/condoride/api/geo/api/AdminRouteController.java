package com.condoride.api.geo.api;

import java.util.List;
import java.util.UUID;

import com.condoride.api.geo.application.GeoCommands.NewRoute;
import com.condoride.api.geo.application.GeoCommands.NewVersion;
import com.condoride.api.geo.application.GeoCommands.PeakHoursInput;
import com.condoride.api.geo.application.GeoCommands.PreviewRequest;
import com.condoride.api.geo.application.GeoCommands.ReverseLink;
import com.condoride.api.geo.application.GeoCommands.RouteChanges;
import com.condoride.api.geo.application.GeoCommands.ServiceWindowInput;
import com.condoride.api.geo.application.PeakHours;
import com.condoride.api.geo.application.RouteService;
import com.condoride.api.geo.application.RouteViews.Preview;
import com.condoride.api.geo.application.RouteViews.RouteDetail;
import com.condoride.api.geo.application.RouteViews.RoutePeakHours;
import com.condoride.api.geo.application.RouteViews.RouteSummary;
import com.condoride.api.geo.application.RouteViews.ServiceWindow;
import com.condoride.api.geo.application.RouteViews.Version;
import com.condoride.api.geo.domain.RouteStatus;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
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
 * Admin routes editor API (API specification §2.9, Figma A03): routes, immutable versions with ordered locations,
 * the preview the editor draws, reverse links and service windows. Every mutation is audited.
 */
@Tag(name = "Admin: routes")
@RestController
@RequestMapping("/admin/v1/routes")
@PreAuthorize(StaffActor.GEO_ADMIN)
class AdminRouteController {

	private final RouteService routes;

	private final PeakHours peakHours;

	AdminRouteController(RouteService routes, PeakHours peakHours) {
		this.routes = routes;
		this.peakHours = peakHours;
	}

	@Operation(operationId = "adminListRoutes", summary = "Routes with their current version")
	@GetMapping
	@PreAuthorize(StaffActor.ROUTE_READER)
	List<RouteSummary> list(@RequestParam(required = false) UUID communityId,
			@RequestParam(required = false) RouteStatus status) {
		return routes.list(communityId, status);
	}

	@Operation(operationId = "adminCreateRoute",
			summary = "Create a DRAFT route; a code already in use is INVALID_STATE (409)")
	@PostMapping
	@ResponseStatus(HttpStatus.CREATED)
	RouteSummary create(@Valid @RequestBody NewRoute request) {
		return routes.create(StaffActor.current(), request);
	}

	@Operation(operationId = "adminGetRoute",
			summary = "Route with the geometry, ordered locations and service windows of its current version")
	@GetMapping("/{id}")
	@PreAuthorize(StaffActor.ROUTE_READER)
	RouteDetail get(@PathVariable UUID id) {
		return routes.get(id);
	}

	@Operation(operationId = "adminUpdateRoute",
			summary = "Rename, change direction or status (DRAFT→ACTIVE needs a version; ACTIVE↔PAUSED; any→RETIRED)")
	@PatchMapping("/{id}")
	RouteSummary update(@PathVariable UUID id, @Valid @RequestBody RouteChanges changes) {
		return routes.update(StaffActor.current(), id, changes);
	}

	@Operation(operationId = "adminCreateRouteVersion",
			summary = "New immutable version from ordered locations; routed, with offsets along the line")
	@PostMapping("/{id}/versions")
	@ResponseStatus(HttpStatus.CREATED)
	RouteDetail createVersion(@PathVariable UUID id, @Valid @RequestBody NewVersion request) {
		return routes.createVersion(StaffActor.current(), id, request);
	}

	@Operation(operationId = "adminListRouteVersions", summary = "All versions of a route, newest first")
	@GetMapping("/{id}/versions")
	@PreAuthorize(StaffActor.ROUTE_READER)
	List<Version> versions(@PathVariable UUID id) {
		return routes.versions(id);
	}

	@Operation(operationId = "adminPreviewRoute",
			summary = "Route line and offsets for ordered locations without saving (for the editor map)")
	@PostMapping("/preview")
	Preview preview(@Valid @RequestBody PreviewRequest request) {
		return routes.preview(request.locations());
	}

	@Operation(operationId = "adminSetReverseRoute",
			summary = "Link the outbound/return pair on both routes; null removes the link")
	@PutMapping("/{id}/reverse")
	RouteSummary setReverse(@PathVariable UUID id, @Valid @RequestBody ReverseLink request) {
		return routes.setReverse(StaffActor.current(), id, request.reverseRouteId());
	}

	@Operation(operationId = "adminReplaceServiceWindows",
			summary = "Replace the weekly service windows (Addis Ababa time, ISO weekday Monday = 1)")
	@PutMapping("/{id}/service-windows")
	List<ServiceWindow> replaceServiceWindows(@PathVariable UUID id,
			@RequestBody @NotNull @Size(max = 70) List<@NotNull @Valid ServiceWindowInput> windows) {
		return routes.replaceServiceWindows(StaffActor.current(), id, windows);
	}

	@Operation(operationId = "adminListPeakHours", summary = "The peak hours of every route that is not retired, by code")
	@GetMapping("/peak-hours")
	@PreAuthorize(StaffActor.DEMAND_READER)
	List<RoutePeakHours> peakHours() {
		return peakHours.list();
	}

	@Operation(operationId = "adminReplacePeakHours",
			summary = "Give a route its own peak hours, or with windows null the usual ones again")
	@PutMapping("/{id}/peak-hours")
	RoutePeakHours replacePeakHours(@PathVariable UUID id, @Valid @RequestBody PeakHoursInput request) {
		return peakHours.replace(StaffActor.current(), id, request);
	}

}
