package com.condoride.api.geo.application;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

import com.condoride.api.geo.domain.GeoTypes;
import com.condoride.api.geo.domain.GeoTypes.CommunityStatus;
import com.condoride.api.geo.domain.GeoTypes.DirectionType;
import com.condoride.api.geo.domain.GeoTypes.MembershipMode;
import com.condoride.api.geo.domain.GeoTypes.PlaceStatus;
import com.condoride.api.geo.domain.GeoTypes.PlaceType;
import com.condoride.api.geo.domain.RouteStatus;
import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;

/**
 * Request bodies of the admin geo endpoints (API specification §2.9). In PATCH bodies an absent or {@code null}
 * field leaves the value unchanged.
 */
public final class GeoCommands {

	static final String NAME = "^(?=.*\\S)[^\\p{Cntrl}<>]{1,120}$";

	/** A UUID, or empty to clear the reference. */
	static final String UUID_OR_EMPTY = "^([0-9a-fA-F]{8}(-[0-9a-fA-F]{4}){3}-[0-9a-fA-F]{12})?$";

	static final String TEXT = "^[^<>]{0,500}$";

	static final String SLUG = "^[a-z0-9]+(-[a-z0-9]+)*$";

	static final String ROUTE_CODE = "^[A-Z0-9][A-Z0-9-]{1,19}$";

	static final String HH_MM = "^([01][0-9]|2[0-3]):[0-5][0-9]$";

	private GeoCommands() {
	}

	@Schema(name = "NewCommunity")
	public record NewCommunity(@NotBlank @Size(max = 60) @Pattern(regexp = SLUG) String slug,
			@NotBlank @Pattern(regexp = NAME) String nameEn, @NotBlank @Pattern(regexp = NAME) String nameAm,
			@Schema(types = { "string", "null" }) @Pattern(regexp = NAME) String subcity,
			@Schema(types = { "string", "null" }) @Pattern(regexp = NAME) String woreda,
			@NotNull @Valid LatLng centroid,
			@Schema(types = { "string", "null" }, description = "Default PLANNED") CommunityStatus status,
			@Schema(types = { "string", "null" }, description = "Default OPEN") MembershipMode membershipMode) {
	}

	@Schema(name = "CommunityPatch")
	public record CommunityChanges(@Schema(types = { "string", "null" }) @Size(max = 60) @Pattern(regexp = SLUG) String slug,
			@Schema(types = { "string", "null" }) @Pattern(regexp = NAME) String nameEn,
			@Schema(types = { "string", "null" }) @Pattern(regexp = NAME) String nameAm,
			@Schema(types = { "string", "null" }) @Pattern(regexp = NAME) String subcity,
			@Schema(types = { "string", "null" }) @Pattern(regexp = NAME) String woreda,
			@Schema(nullable = true) @Valid LatLng centroid,
			@Schema(types = { "string", "null" }) CommunityStatus status,
			@Schema(types = { "string", "null" }) MembershipMode membershipMode) {
	}

	/**
	 * {@code pickupAllowed} must be false until the place has passed the compliance check: create the place, run
	 * {@code POST /admin/v1/places/{id}/compliance-check}, then PATCH {@code pickupAllowed: true}.
	 */
	@Schema(name = "NewPlace")
	public record NewPlace(@NotNull PlaceType type, @Schema(types = { "string", "null" }) UUID communityId,
			@NotBlank @Pattern(regexp = NAME) String nameEn, @NotBlank @Pattern(regexp = NAME) String nameAm,
			@Schema(types = { "string", "null" }) @Pattern(regexp = TEXT) String instructionsEn,
			@Schema(types = { "string", "null" }) @Pattern(regexp = TEXT) String instructionsAm,
			@Schema(types = { "string", "null" }) @Pattern(regexp = NAME) String subcity,
			@Schema(types = { "string", "null" }) @Pattern(regexp = NAME) String woreda,
			@NotNull @Valid LatLng location, boolean pickupAllowed,
			@Schema(types = { "boolean", "null" }, description = "Default true") Boolean dropoffAllowed,
			@Schema(types = { "string", "null" }, description = "Default ACTIVE") PlaceStatus status,
			@Schema(nullable = true) @Size(max = 30) List<@Valid AliasInput> aliases) {
	}

	/** @param communityId an empty string clears the community */
	@Schema(name = "PlacePatch")
	public record PlaceChanges(@Schema(types = { "string", "null" }) PlaceType type,
			@Schema(types = { "string", "null" }, description = "Community id; an empty string clears it")
			@Pattern(regexp = UUID_OR_EMPTY) String communityId,
			@Schema(types = { "string", "null" }) @Pattern(regexp = NAME) String nameEn,
			@Schema(types = { "string", "null" }) @Pattern(regexp = NAME) String nameAm,
			@Schema(types = { "string", "null" }) @Pattern(regexp = TEXT) String instructionsEn,
			@Schema(types = { "string", "null" }) @Pattern(regexp = TEXT) String instructionsAm,
			@Schema(types = { "string", "null" }) @Pattern(regexp = NAME) String subcity,
			@Schema(types = { "string", "null" }) @Pattern(regexp = NAME) String woreda,
			@Schema(nullable = true) @Valid LatLng location,
			@Schema(types = { "boolean", "null" }) Boolean pickupAllowed,
			@Schema(types = { "boolean", "null" }) Boolean dropoffAllowed,
			@Schema(types = { "string", "null" }) PlaceStatus status) {
	}

	/** @param lang {@code en}, {@code am} or {@code am-Latn} (Amharic in Latin letters, for example "Megenagna") */
	@Schema(name = "PlaceAliasInput")
	public record AliasInput(@NotBlank @Size(max = 120) @Pattern(regexp = NAME) String alias,
			@NotBlank @Pattern(regexp = GeoTypes.ALIAS_LANGS) String lang) {
	}

	@Schema(name = "ComplianceCheck")
	public record ComplianceCheck(@Schema(types = { "string", "null" }) @Size(max = 500) String note) {
	}

	@Schema(name = "NewPickupZone")
	public record NewPickupZone(@Schema(types = { "string", "null" }) UUID communityId,
			@NotBlank @Pattern(regexp = NAME) String nameEn, @NotBlank @Pattern(regexp = NAME) String nameAm,
			@NotNull @Valid LatLng centroid,
			@Schema(types = { "string", "null" }, description = "Default ACTIVE") PlaceStatus status) {
	}

	@Schema(name = "PickupZonePatch")
	public record PickupZoneChanges(@Schema(types = { "string", "null" }) UUID communityId,
			@Schema(types = { "string", "null" }) @Pattern(regexp = NAME) String nameEn,
			@Schema(types = { "string", "null" }) @Pattern(regexp = NAME) String nameAm,
			@Schema(nullable = true) @Valid LatLng centroid,
			@Schema(types = { "string", "null" }) PlaceStatus status) {
	}

	@Schema(name = "PickupZonePlaces")
	public record ZonePlaces(@NotNull @Size(max = 200) List<@NotNull UUID> placeIds) {
	}

	/** A new route starts as DRAFT; add a version, then PATCH {@code status: ACTIVE}. */
	@Schema(name = "NewRoute")
	public record NewRoute(@NotBlank @Pattern(regexp = ROUTE_CODE) String code,
			@NotBlank @Pattern(regexp = NAME) String nameEn, @NotBlank @Pattern(regexp = NAME) String nameAm,
			@Schema(types = { "string", "null" }) UUID originCommunityId, @NotNull DirectionType directionType) {
	}

	@Schema(name = "RoutePatch")
	public record RouteChanges(@Schema(types = { "string", "null" }) @Pattern(regexp = NAME) String nameEn,
			@Schema(types = { "string", "null" }) @Pattern(regexp = NAME) String nameAm,
			@Schema(types = { "string", "null" }) DirectionType directionType,
			@Schema(types = { "string", "null" }) RouteStatus status) {
	}

	@Schema(name = "RouteLocationInput")
	public record LocationInput(@NotNull UUID placeId, boolean pickupAllowed, boolean dropoffAllowed) {
	}

	@Schema(name = "NewRouteVersion")
	public record NewVersion(@NotNull @Size(max = 50) List<@NotNull @Valid LocationInput> locations,
			@Schema(types = { "string", "null" }, description = "Default now") Instant effectiveFrom) {
	}

	@Schema(name = "RoutePreviewRequest")
	public record PreviewRequest(@NotNull @Size(max = 50) List<@NotNull @Valid LocationInput> locations) {
	}

	@Schema(name = "RouteReverse")
	public record ReverseLink(@Schema(types = { "string", "null" }) UUID reverseRouteId) {
	}

	/** @param weekday ISO weekday, Monday = 1 */
	@Schema(name = "ServiceWindowInput")
	public record ServiceWindowInput(@Min(1) @Max(7) int weekday, @NotBlank @Pattern(regexp = HH_MM) String start,
			@NotBlank @Pattern(regexp = HH_MM) String end) {
	}

	/** @param windows {@code null}: the usual peak hours; empty: none at all */
	@Schema(name = "PeakHoursInput")
	public record PeakHoursInput(@Schema(types = { "array", "null" }) @Size(
			max = 70) List<@NotNull @Valid ServiceWindowInput> windows) {
	}

}
