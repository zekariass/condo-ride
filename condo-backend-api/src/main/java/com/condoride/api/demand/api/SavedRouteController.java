package com.condoride.api.demand.api;

import java.net.URI;
import java.util.List;
import java.util.UUID;

import com.condoride.api.demand.application.SavedRouteDesk;
import com.condoride.api.demand.application.SavedRouteViews.SavedRouteView;
import com.condoride.api.passenger.application.SavedRouteCommands.NewSavedRoute;
import com.condoride.api.passenger.application.SavedRouteCommands.SavedRoutePatch;
import com.condoride.api.platform.security.CurrentUser;
import com.condoride.api.platform.web.IfMatch;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;

import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

/**
 * Saved routes and route alerts (API specification §3.4). Reading carries no ETag: {@code nextRides} changes without a
 * new version, so a client that revalidated by version would keep the old number. {@code If-Match} takes the
 * {@code version} of the body.
 */
@Tag(name = "Saved routes")
@RestController
@RequestMapping("/v1/me/saved-routes")
@PreAuthorize("hasRole('PASSENGER')")
class SavedRouteController {

	private final SavedRouteDesk desk;

	SavedRouteController(SavedRouteDesk desk) {
		this.desk = desk;
	}

	@Operation(operationId = "listSavedRoutes", summary = "My saved routes and route alerts, oldest first")
	@GetMapping
	List<SavedRouteView> list() {
		return desk.list(CurrentUser.id());
	}

	@Operation(operationId = "getSavedRoute", summary = "One of my saved routes")
	@GetMapping("/{id}")
	SavedRouteView get(@PathVariable UUID id) {
		return desk.get(CurrentUser.id(), id);
	}

	@Operation(operationId = "createSavedRoute",
			summary = "Save a way; with alertsEnabled I am told when a ride for it is published")
	@PostMapping
	@ResponseStatus(HttpStatus.CREATED)
	ResponseEntity<SavedRouteView> create(@Valid @RequestBody NewSavedRoute request) {
		SavedRouteView created = desk.create(CurrentUser.id(), request);
		return ResponseEntity.created(URI.create("/v1/me/saved-routes/" + created.id()))
			.eTag(tag(created))
			.body(created);
	}

	@Operation(operationId = "updateSavedRoute",
			summary = "Change it or turn its alerts on and off; send If-Match to reject concurrent edits")
	@PatchMapping("/{id}")
	ResponseEntity<SavedRouteView> update(@PathVariable UUID id, @Valid @RequestBody SavedRoutePatch patch,
			@RequestHeader(value = HttpHeaders.IF_MATCH, required = false) String ifMatch) {
		SavedRouteView updated = desk.update(CurrentUser.id(), id, IfMatch.versions(ifMatch), patch);
		return ResponseEntity.ok().eTag(tag(updated)).body(updated);
	}

	@Operation(operationId = "deleteSavedRoute", summary = "Also when it is gone already")
	@DeleteMapping("/{id}")
	@ResponseStatus(HttpStatus.NO_CONTENT)
	void delete(@PathVariable UUID id) {
		desk.delete(CurrentUser.id(), id);
	}

	private static String tag(SavedRouteView route) {
		return "\"" + route.version() + "\"";
	}

}
