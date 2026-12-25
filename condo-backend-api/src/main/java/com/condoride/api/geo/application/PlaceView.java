package com.condoride.api.geo.application;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

import com.condoride.api.geo.domain.GeoTypes.PlaceStatus;
import com.condoride.api.geo.domain.GeoTypes.PlaceType;
import io.swagger.v3.oas.annotations.media.Schema;

/**
 * A hub, landmark, destination or stop. {@code pickupAllowed} is only true after the stop compliance check
 * ({@code complianceCheckedAt}, REG-04).
 */
@Schema(name = "Place")
public record PlaceView(UUID id, PlaceType type, @Schema(types = { "string", "null" }) UUID communityId,
		String nameEn, String nameAm, @Schema(types = { "string", "null" }) String instructionsEn,
		@Schema(types = { "string", "null" }) String instructionsAm,
		@Schema(types = { "string", "null" }) String subcity, @Schema(types = { "string", "null" }) String woreda,
		LatLng location, boolean pickupAllowed, boolean dropoffAllowed,
		@Schema(types = { "string", "null" }) Instant complianceCheckedAt, PlaceStatus status,
		List<PlaceAlias> aliases) {

	public PlaceView {
		aliases = List.copyOf(aliases);
	}

	PlaceView withAliases(List<PlaceAlias> value) {
		return new PlaceView(id, type, communityId, nameEn, nameAm, instructionsEn, instructionsAm, subcity, woreda,
				location, pickupAllowed, dropoffAllowed, complianceCheckedAt, status, value);
	}

	/** @param lang {@code en}, {@code am} or {@code am-Latn} (Amharic in Latin letters) */
	@Schema(name = "PlaceAlias")
	public record PlaceAlias(String alias, @Schema(allowableValues = { "en", "am", "am-Latn" }) String lang) {
	}

}
