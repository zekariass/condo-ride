package com.condoride.api.geo.infrastructure;

import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.stream.Collectors;

import com.condoride.api.geo.application.LatLng;
import com.condoride.api.geo.application.PickupZoneView;
import com.condoride.api.geo.domain.GeoTypes.PlaceStatus;
import com.condoride.jooq.geo.tables.records.PickupZonesRecord;
import org.jooq.Condition;
import org.jooq.DSLContext;
import org.jooq.impl.DSL;

import org.springframework.stereotype.Repository;

import static com.condoride.jooq.geo.Tables.PICKUP_ZONES;
import static com.condoride.jooq.geo.Tables.PICKUP_ZONE_PLACES;

@Repository
public class PickupZoneStore {

	private final DSLContext db;

	PickupZoneStore(DSLContext db) {
		this.db = db;
	}

	/** @param communityId and {@code statuses}: {@code null} for no filter */
	public List<PickupZoneView> findAll(UUID communityId, Collection<PlaceStatus> statuses) {
		Condition condition = DSL.noCondition();
		if (communityId != null) {
			condition = condition.and(PICKUP_ZONES.COMMUNITY_ID.eq(communityId));
		}
		if (statuses != null) {
			condition = condition.and(PICKUP_ZONES.STATUS.in(statuses.stream().map(Enum::name).toList()));
		}
		return withPlaces(db.selectFrom(PICKUP_ZONES)
			.where(condition)
			.orderBy(PICKUP_ZONES.NAME_EN, PICKUP_ZONES.ID)
			.fetch());
	}

	public Optional<PickupZoneView> find(UUID id) {
		return db.selectFrom(PICKUP_ZONES)
			.where(PICKUP_ZONES.ID.eq(id))
			.fetchOptional()
			.map(row -> withPlaces(List.of(row)).getFirst());
	}

	public Optional<PickupZoneView> lock(UUID id) {
		return db.selectFrom(PICKUP_ZONES)
			.where(PICKUP_ZONES.ID.eq(id))
			.forUpdate()
			.fetchOptional()
			.map(row -> withPlaces(List.of(row)).getFirst());
	}

	public void insert(PickupZoneView zone) {
		db.insertInto(PICKUP_ZONES).set(record(zone)).execute();
	}

	public void update(PickupZoneView zone) {
		db.update(PICKUP_ZONES).set(record(zone)).where(PICKUP_ZONES.ID.eq(zone.id())).execute();
	}

	public void replacePlaces(UUID zoneId, Collection<UUID> placeIds) {
		db.deleteFrom(PICKUP_ZONE_PLACES).where(PICKUP_ZONE_PLACES.ZONE_ID.eq(zoneId)).execute();
		for (UUID placeId : placeIds) {
			db.insertInto(PICKUP_ZONE_PLACES)
				.set(PICKUP_ZONE_PLACES.ZONE_ID, zoneId)
				.set(PICKUP_ZONE_PLACES.PLACE_ID, placeId)
				.execute();
		}
	}

	private PickupZonesRecord record(PickupZoneView zone) {
		PickupZonesRecord record = db.newRecord(PICKUP_ZONES);
		record.setId(zone.id())
			.setCommunityId(zone.communityId())
			.setNameEn(zone.nameEn())
			.setNameAm(zone.nameAm())
			.setCentroid(zone.centroid().toPoint())
			.setStatus(zone.status().name());
		return record;
	}

	private List<PickupZoneView> withPlaces(List<PickupZonesRecord> rows) {
		if (rows.isEmpty()) {
			return List.of();
		}
		Map<UUID, List<UUID>> places = db.selectFrom(PICKUP_ZONE_PLACES)
			.where(PICKUP_ZONE_PLACES.ZONE_ID.in(rows.stream().map(PickupZonesRecord::getId).toList()))
			.orderBy(PICKUP_ZONE_PLACES.PLACE_ID)
			.fetch()
			.stream()
			.collect(Collectors.groupingBy(link -> link.getZoneId(),
					Collectors.mapping(link -> link.getPlaceId(), Collectors.toList())));
		return rows.stream()
			.map(row -> new PickupZoneView(row.getId(), row.getCommunityId(), row.getNameEn(), row.getNameAm(),
					LatLng.of(row.getCentroid()), PlaceStatus.valueOf(row.getStatus()),
					places.getOrDefault(row.getId(), List.of())))
			.toList();
	}

}
