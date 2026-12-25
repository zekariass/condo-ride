package com.condoride.api.geo.application;

import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import java.util.UUID;

import com.condoride.api.admin.application.AuditTrail;
import com.condoride.api.geo.application.GeoCommands.NewPickupZone;
import com.condoride.api.geo.application.GeoCommands.PickupZoneChanges;
import com.condoride.api.geo.domain.GeoTypes.PlaceStatus;
import com.condoride.api.geo.infrastructure.CommunityStore;
import com.condoride.api.geo.infrastructure.PickupZoneStore;
import com.condoride.api.geo.infrastructure.PlaceStore;
import com.condoride.api.platform.id.Ids;
import com.condoride.api.platform.web.problem.ApiException;
import com.condoride.api.platform.web.problem.ErrorCode;
import com.condoride.api.platform.web.problem.FieldErrors;

import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionTemplate;

/** Pickup zones: an operational grouping of places. The exact boarding place stays authoritative. */
@Service
public class PickupZoneService {

	private final PickupZoneStore zones;

	private final PlaceStore places;

	private final CommunityStore communities;

	private final AuditTrail audit;

	private final TransactionTemplate tx;

	PickupZoneService(PickupZoneStore zones, PlaceStore places, CommunityStore communities, AuditTrail audit,
			TransactionTemplate tx) {
		this.zones = zones;
		this.places = places;
		this.communities = communities;
		this.audit = audit;
		this.tx = tx;
	}

	/** ACTIVE zones, optionally of one community. */
	public List<PickupZoneView> listPublic(UUID communityId) {
		return zones.findAll(communityId, List.of(PlaceStatus.ACTIVE));
	}

	public List<PickupZoneView> list(UUID communityId, PlaceStatus status) {
		return zones.findAll(communityId, status == null ? null : List.of(status));
	}

	public PickupZoneView create(Actor actor, NewPickupZone request) {
		PickupZoneView zone = new PickupZoneView(Ids.newId(), request.communityId(), request.nameEn().strip(),
				request.nameAm().strip(), request.centroid(),
				request.status() == null ? PlaceStatus.ACTIVE : request.status(), List.of());
		return tx.execute(status -> {
			requireCommunity(zone.communityId());
			zones.insert(zone);
			audit.record(actor.entry("GEO_PICKUP_ZONE_CREATED", "PICKUP_ZONE", zone.id()).after(zone));
			return zone;
		});
	}

	public PickupZoneView update(Actor actor, UUID id, PickupZoneChanges changes) {
		return tx.execute(status -> {
			PickupZoneView before = zones.lock(id).orElseThrow(() -> new ApiException(ErrorCode.NOT_FOUND));
			PickupZoneView after = new PickupZoneView(id,
					changes.communityId() == null ? before.communityId() : changes.communityId(),
					Strings.orStripped(changes.nameEn(), before.nameEn()),
					Strings.orStripped(changes.nameAm(), before.nameAm()),
					changes.centroid() == null ? before.centroid() : changes.centroid(),
					changes.status() == null ? before.status() : changes.status(), before.placeIds());
			if (changes.communityId() != null) {
				requireCommunity(changes.communityId());
			}
			zones.update(after);
			audit.record(actor.entry("GEO_PICKUP_ZONE_UPDATED", "PICKUP_ZONE", id).before(before).after(after));
			return after;
		});
	}

	/** Replaces the zone's places ({@code PUT /admin/v1/pickup-zones/{id}/places}). */
	public PickupZoneView replacePlaces(Actor actor, UUID id, List<UUID> placeIds) {
		Set<UUID> unique = new LinkedHashSet<>(placeIds);
		return tx.execute(status -> {
			PickupZoneView before = zones.lock(id).orElseThrow(() -> new ApiException(ErrorCode.NOT_FOUND));
			Set<UUID> existing = Set.copyOf(places.existing(unique));
			FieldErrors errors = new FieldErrors();
			List<UUID> ordered = new ArrayList<>(placeIds);
			for (int i = 0; i < ordered.size(); i++) {
				if (!existing.contains(ordered.get(i))) {
					errors.add("placeIds[" + i + "]", "unknown place");
				}
			}
			errors.throwIfAny();
			zones.replacePlaces(id, unique);
			PickupZoneView after = zones.find(id).orElseThrow();
			audit.record(actor.entry("GEO_PICKUP_ZONE_PLACES_REPLACED", "PICKUP_ZONE", id)
				.before(before.placeIds())
				.after(after.placeIds()));
			return after;
		});
	}

	private void requireCommunity(UUID communityId) {
		if (communityId != null && !communities.exists(communityId)) {
			throw FieldErrors.of("communityId", "unknown community");
		}
	}

}
