package com.condoride.api.geo.application;

import java.util.Collection;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.stream.Collectors;

import com.condoride.api.geo.domain.GeoTypes.PlaceStatus;
import com.condoride.api.geo.infrastructure.PlaceStore;

import org.springframework.stereotype.Service;

/** Places for other modules: what passengers see of a stop, and which stops are near. */
@Service
public class PlaceCatalog {

	private final PlaceStore places;

	PlaceCatalog(PlaceStore places) {
		this.places = places;
	}

	/** By place id, whatever the place's status; unknown ids are left out. */
	public Map<UUID, StopPlace> findAll(Collection<UUID> ids) {
		return places.findAll(ids)
			.values()
			.stream()
			.collect(Collectors.toMap(PlaceView::id, place -> new StopPlace(place.id(), place.nameEn(), place.nameAm(),
					place.location(), place.instructionsEn(), place.instructionsAm())));
	}

	/** Where an ACTIVE place is; empty for any other. */
	public Optional<LatLng> locate(UUID placeId) {
		return places.find(placeId).filter(place -> place.status() == PlaceStatus.ACTIVE).map(PlaceView::location);
	}

	/** ACTIVE places within {@code radiusM} straight-line metres, with their distance in metres. */
	public Map<UUID, Double> within(LatLng point, double radiusM) {
		return places.within(point.toPoint(), radiusM);
	}

	/**
	 * {@link #within} around several ACTIVE places at once, by the id of the place in the middle, which is among its own
	 * neighbours. Places that are not ACTIVE are left out.
	 */
	public Map<UUID, Map<UUID, Double>> near(Collection<UUID> placeIds, double radiusM) {
		return placeIds.isEmpty() ? Map.of() : places.near(placeIds, radiusM);
	}

	/** Both instructions may be {@code null}. */
	public record StopPlace(UUID id, String nameEn, String nameAm, LatLng location, String instructionsEn,
			String instructionsAm) {
	}

}
