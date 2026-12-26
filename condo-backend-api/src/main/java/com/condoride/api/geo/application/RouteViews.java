package com.condoride.api.geo.application;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

import com.condoride.api.geo.application.RoutingProvider.Source;
import com.condoride.api.geo.domain.GeoTypes.DirectionType;
import com.condoride.api.geo.domain.GeoTypes.PlaceType;
import com.condoride.api.geo.domain.RouteStatus;
import io.swagger.v3.oas.annotations.media.Schema;

/** Response shapes of registered routes (API specification §2.2, §2.9). */
public final class RouteViews {

	private RouteViews() {
	}

	/**
	 * @param stopCount locations of the current version (0 without one)
	 * @param currentVersion the newest version already in effect, or {@code null}
	 */
	@Schema(name = "RouteSummary")
	public record RouteSummary(UUID id, String code, String nameEn, String nameAm,
			@Schema(types = { "string", "null" }) UUID originCommunityId, DirectionType directionType,
			@Schema(types = { "string", "null" }) UUID reverseRouteId, RouteStatus status, int stopCount,
			@Schema(nullable = true) VersionSummary currentVersion) {
	}

	/** {@link RouteSummary} plus the geometry, ordered locations and service windows of the current version. */
	@Schema(name = "RouteDetail")
	public record RouteDetail(UUID id, String code, String nameEn, String nameAm,
			@Schema(types = { "string", "null" }) UUID originCommunityId, DirectionType directionType,
			@Schema(types = { "string", "null" }) UUID reverseRouteId, RouteStatus status, int stopCount,
			@Schema(nullable = true) VersionSummary currentVersion, @Schema(nullable = true) LineGeometry geometry,
			List<Location> locations, List<ServiceWindow> serviceWindows) {

		public RouteDetail {
			locations = List.copyOf(locations);
			serviceWindows = List.copyOf(serviceWindows);
		}

		static RouteDetail of(RouteSummary summary, LineGeometry geometry, List<Location> locations,
				List<ServiceWindow> windows) {
			return new RouteDetail(summary.id(), summary.code(), summary.nameEn(), summary.nameAm(),
					summary.originCommunityId(), summary.directionType(), summary.reverseRouteId(), summary.status(),
					summary.stopCount(), summary.currentVersion(), geometry, locations, windows);
		}

	}

	/** @param routingSource {@code STRAIGHT_LINE} means the fallback answered: distances and times are approximate */
	@Schema(name = "RouteVersionSummary")
	public record VersionSummary(UUID id, int version, int distanceM, int typicalDurationS, Instant effectiveFrom,
			Source routingSource) {
	}

	/** One entry of {@code GET /admin/v1/routes/{id}/versions}, newest first. */
	@Schema(name = "RouteVersion")
	public record Version(UUID id, int version, int distanceM, int typicalDurationS, Instant effectiveFrom,
			Source routingSource, @Schema(types = { "string", "null" }) UUID approvedBy, Instant createdAt,
			int stopCount, boolean current) {
	}

	/**
	 * @param offsetM metres from the first location along the route geometry
	 * @param typicalOffsetS typical seconds from the first location
	 */
	@Schema(name = "RouteLocation")
	public record Location(int seq, UUID placeId, PlaceBrief place, int offsetM, int typicalOffsetS,
			boolean pickupAllowed, boolean dropoffAllowed) {
	}

	@Schema(name = "RouteLocationPlace")
	public record PlaceBrief(String nameEn, String nameAm, PlaceType type, LatLng location) {
	}

	/**
	 * Weekly service hours in Addis Ababa wall-clock time.
	 *
	 * @param weekday ISO weekday, Monday = 1 … Sunday = 7
	 * @param start {@code HH:mm}
	 * @param end {@code HH:mm}, after {@code start}
	 */
	@Schema(name = "ServiceWindow")
	public record ServiceWindow(int weekday, String start, String end) {
	}

	/**
	 * @param own whether the route has peak hours of its own; otherwise {@code windows} are the usual ones
	 * @param windows in the order of the week, in Addis Ababa wall-clock time; empty: no peak hours
	 */
	@Schema(name = "RoutePeakHours")
	public record RoutePeakHours(UUID id, String code, String nameEn, String nameAm, DirectionType directionType,
			RouteStatus status, boolean own, List<ServiceWindow> windows) {
	}

	/** {@code POST /admin/v1/routes/preview}: the routed line and offsets, nothing saved. */
	@Schema(name = "RoutePreview")
	public record Preview(LineGeometry geometry, int distanceM, int typicalDurationS, Source routingSource,
			List<PreviewLocation> locations) {

		public Preview {
			locations = List.copyOf(locations);
		}

	}

	@Schema(name = "RoutePreviewLocation")
	public record PreviewLocation(int seq, UUID placeId, int offsetM, int typicalOffsetS) {
	}

}
