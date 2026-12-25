package com.condoride.api.geo.application;

import java.util.List;
import java.util.UUID;

import com.condoride.api.geo.domain.GeoTypes.PlaceStatus;
import io.swagger.v3.oas.annotations.media.Schema;

/** An operational grouping of nearby places; the exact boarding place stays authoritative. */
@Schema(name = "PickupZone")
public record PickupZoneView(UUID id, @Schema(types = { "string", "null" }) UUID communityId, String nameEn,
		String nameAm, LatLng centroid, PlaceStatus status, List<UUID> placeIds) {

	public PickupZoneView {
		placeIds = List.copyOf(placeIds);
	}

}
