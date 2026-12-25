package com.condoride.api.geo.api;

import java.time.Duration;
import java.util.List;
import java.util.UUID;

import com.condoride.api.geo.application.CommunityService;
import com.condoride.api.geo.application.CommunityView;
import com.condoride.api.geo.application.LatLng;
import com.condoride.api.geo.application.PickupZoneService;
import com.condoride.api.geo.application.PickupZoneView;
import com.condoride.api.geo.application.PlaceMatch;
import com.condoride.api.geo.application.PlaceService;
import com.condoride.api.geo.application.RouteService;
import com.condoride.api.geo.application.RouteViews.Location;
import com.condoride.api.geo.application.RouteViews.RouteDetail;
import com.condoride.api.geo.domain.GeoTypes.PlaceType;
import com.condoride.api.platform.web.ETags;
import com.condoride.api.platform.web.problem.FieldErrors;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.Size;
import tools.jackson.databind.json.JsonMapper;

import org.springframework.http.CacheControl;
import org.springframework.http.HttpHeaders;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/**
 * Geography reference data for riders and drivers (API specification §2.2). These need a user token like the rest
 * of {@code /v1}: the app reads them after sign-in and caches them (ETag on communities).
 */
@Tag(name = "Reference data")
@RestController
@RequestMapping("/v1")
class ReferenceDataController {

	private static final CacheControl REFERENCE = CacheControl.maxAge(Duration.ofMinutes(5)).cachePrivate();

	private final CommunityService communities;

	private final PlaceService places;

	private final PickupZoneService zones;

	private final RouteService routes;

	private final JsonMapper json;

	ReferenceDataController(CommunityService communities, PlaceService places, PickupZoneService zones,
			RouteService routes, JsonMapper json) {
		this.communities = communities;
		this.places = places;
		this.zones = zones;
		this.routes = routes;
		this.json = json;
	}

	@Operation(operationId = "listCommunities", summary = "Communities riders can pick (PILOT and ACTIVE); ETag")
	@GetMapping("/communities")
	ResponseEntity<List<CommunityView>> communities(
			@RequestHeader(value = HttpHeaders.IF_NONE_MATCH, required = false) String ifNoneMatch) {
		return ETags.cacheable(communities.listPublic(), json, ifNoneMatch, REFERENCE);
	}

	@Operation(operationId = "searchPlaces",
			summary = "Place search over English and Amharic names and aliases (trigram), best match first")
	@GetMapping("/places")
	List<PlaceMatch> places(
			@Parameter(description = "Free text: English, Amharic (ፊደል) or transliterated (\"Megenagna\")")
			@RequestParam(required = false) @Size(max = 100) String query,
			@Parameter(description = "Bias towards this point: `lat,lng`, for example `9.02,38.80`")
			@RequestParam(required = false) String near, @RequestParam(required = false) PlaceType type,
			@RequestParam(required = false) UUID communityId,
			@RequestParam(required = false) @Min(1) @Max(100) Integer limit) {
		return places.search(query, parseNear(near), type, communityId, limit);
	}

	@Operation(operationId = "listPickupZones", summary = "Active pickup zones; the exact places stay authoritative")
	@GetMapping("/pickup-zones")
	List<PickupZoneView> pickupZones(@RequestParam(required = false) UUID communityId) {
		return zones.listPublic(communityId);
	}

	@Operation(operationId = "listRoutes",
			summary = "Active routes with their current version, ordered locations and service windows")
	@GetMapping("/routes")
	List<RouteDetail> routes(@RequestParam(required = false) UUID communityId) {
		return routes.listPublic(communityId);
	}

	@Operation(operationId = "listRouteLocations",
			summary = "Ordered locations of an active route with pickup/drop-off permissions and offsets")
	@GetMapping("/routes/{id}/locations")
	List<Location> routeLocations(@PathVariable UUID id) {
		return routes.publicLocations(id);
	}

	static LatLng parseNear(String near) {
		if (near == null || near.isBlank()) {
			return null;
		}
		String[] parts = near.split(",");
		try {
			if (parts.length == 2) {
				double lat = Double.parseDouble(parts[0].strip());
				double lng = Double.parseDouble(parts[1].strip());
				if (lat >= -90 && lat <= 90 && lng >= -180 && lng <= 180) {
					return new LatLng(lat, lng);
				}
			}
		}
		catch (NumberFormatException ex) {
			// falls through to the validation error
		}
		throw FieldErrors.of("near", "use lat,lng, for example 9.02,38.80");
	}

}
