package com.condoride.api.geo.application;

import java.util.UUID;

import com.condoride.api.geo.domain.GeoTypes.CommunityStatus;
import com.condoride.api.geo.domain.GeoTypes.MembershipMode;
import io.swagger.v3.oas.annotations.media.Schema;

/** A condominium community (database design §6). */
@Schema(name = "Community")
public record CommunityView(UUID id, String slug, String nameEn, String nameAm,
		@Schema(types = { "string", "null" }) String subcity, @Schema(types = { "string", "null" }) String woreda,
		LatLng centroid, CommunityStatus status, MembershipMode membershipMode) {
}
