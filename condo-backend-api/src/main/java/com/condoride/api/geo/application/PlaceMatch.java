package com.condoride.api.geo.application;

import java.util.List;
import java.util.UUID;

import com.condoride.api.geo.application.PlaceView.PlaceAlias;
import com.condoride.api.geo.domain.GeoTypes.PlaceType;
import io.swagger.v3.oas.annotations.media.Schema;

/** A place search result for riders and drivers ({@code GET /v1/places}); only ACTIVE places are returned. */
public record PlaceMatch(UUID id, PlaceType type, @Schema(types = { "string", "null" }) UUID communityId,
		String nameEn, String nameAm, @Schema(types = { "string", "null" }) String instructionsEn,
		@Schema(types = { "string", "null" }) String instructionsAm, LatLng location, boolean pickupAllowed,
		boolean dropoffAllowed, List<PlaceAlias> aliases,
		@Schema(types = { "integer", "null" }, description = "Straight-line metres from `near`, when given")
		Integer distanceM) {

	static PlaceMatch of(PlaceView place, Integer distanceM) {
		return new PlaceMatch(place.id(), place.type(), place.communityId(), place.nameEn(), place.nameAm(),
				place.instructionsEn(), place.instructionsAm(), place.location(), place.pickupAllowed(),
				place.dropoffAllowed(), place.aliases(), distanceM);
	}

}
