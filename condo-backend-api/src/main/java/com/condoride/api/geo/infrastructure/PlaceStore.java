package com.condoride.api.geo.infrastructure;

import java.time.Instant;
import java.util.Collection;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.stream.Collectors;

import com.condoride.api.geo.application.LatLng;
import com.condoride.api.geo.application.PlaceView;
import com.condoride.api.geo.application.PlaceView.PlaceAlias;
import com.condoride.api.geo.domain.GeoTypes.PlaceStatus;
import com.condoride.api.geo.domain.GeoTypes.PlaceType;
import com.condoride.jooq.geo.tables.Places;
import com.condoride.jooq.geo.tables.records.PlacesRecord;
import org.jooq.Condition;
import org.jooq.DSLContext;
import org.jooq.Field;
import org.jooq.SortField;
import org.jooq.impl.DSL;
import org.locationtech.jts.geom.Point;

import org.springframework.stereotype.Repository;

import static com.condoride.jooq.geo.Tables.PLACES;
import static com.condoride.jooq.geo.Tables.PLACE_ALIASES;

/**
 * Places and their aliases. Search ranks English and Amharic names and aliases (including {@code am-Latn}
 * transliterations) by {@code pg_trgm} {@code word_similarity}, plus a boost for plain substring matches; the
 * trigram GIN indexes on names and aliases serve the substring filters.
 */
@Repository
public class PlaceStore {

	/** Below this trigram score a name only matches if it contains the query. */
	static final double MIN_SCORE = 0.3;

	private final DSLContext db;

	PlaceStore(DSLContext db) {
		this.db = db;
	}

	public Optional<PlaceView> find(UUID id) {
		return db.selectFrom(PLACES).where(PLACES.ID.eq(id)).fetchOptional().map(this::withAliases);
	}

	public Optional<PlaceView> lock(UUID id) {
		return db.selectFrom(PLACES).where(PLACES.ID.eq(id)).forUpdate().fetchOptional().map(this::withAliases);
	}

	/**
	 * Like {@link #findAll}, keeping the places unchanged until the transaction ends ({@code FOR SHARE}, in id order).
	 * Call it after locking the route, never before.
	 */
	public Map<UUID, PlaceView> lockAllShared(Collection<UUID> ids) {
		if (ids.isEmpty()) {
			return Map.of();
		}
		List<PlaceView> places = withAliases(
				db.selectFrom(PLACES).where(PLACES.ID.in(ids)).orderBy(PLACES.ID).forShare().fetch());
		return places.stream().collect(Collectors.toMap(PlaceView::id, place -> place));
	}

	/** The places with these ids, by id (missing ids are absent). */
	public Map<UUID, PlaceView> findAll(Collection<UUID> ids) {
		if (ids.isEmpty()) {
			return Map.of();
		}
		List<PlaceView> places = withAliases(db.selectFrom(PLACES).where(PLACES.ID.in(ids)).fetch());
		return places.stream().collect(Collectors.toMap(PlaceView::id, place -> place));
	}

	/** ACTIVE places within {@code radiusM} straight-line metres, with their distance in metres. */
	public Map<UUID, Double> within(Point point, double radiusM) {
		Field<?> centre = DSL.val(point, PLACES.LOCATION.getDataType());
		Field<Double> distance = DSL.field("ST_Distance({0}, {1}::geography)", Double.class, PLACES.LOCATION, centre);
		return db.select(PLACES.ID, distance)
			.from(PLACES)
			.where(PLACES.STATUS.eq(PlaceStatus.ACTIVE.name()))
			.and(DSL.condition("ST_DWithin({0}, {1}::geography, {2})", PLACES.LOCATION, centre, DSL.val(radiusM)))
			.fetchMap(PLACES.ID, distance);
	}

	/** The same around each of these ACTIVE places, by its id. */
	public Map<UUID, Map<UUID, Double>> near(Collection<UUID> ids, double radiusM) {
		Places middle = PLACES.as("middle");
		Field<Double> distance = DSL.field("ST_Distance({0}, {1})", Double.class, PLACES.LOCATION, middle.LOCATION);
		Map<UUID, Map<UUID, Double>> near = new HashMap<>();
		db.select(middle.ID, PLACES.ID, distance)
			.from(middle)
			.join(PLACES)
			.on(DSL.condition("ST_DWithin({0}, {1}, {2})", PLACES.LOCATION, middle.LOCATION, DSL.val(radiusM)))
			.where(middle.ID.in(ids))
			.and(middle.STATUS.eq(PlaceStatus.ACTIVE.name()))
			.and(PLACES.STATUS.eq(PlaceStatus.ACTIVE.name()))
			.forEach(row -> near.computeIfAbsent(row.value1(), id -> new HashMap<>()).put(row.value2(), row.value3()));
		return near;
	}

	/** Existing ids among {@code ids}. */
	public List<UUID> existing(Collection<UUID> ids) {
		if (ids.isEmpty()) {
			return List.of();
		}
		return db.select(PLACES.ID).from(PLACES).where(PLACES.ID.in(ids)).fetch(PLACES.ID);
	}

	public Optional<PlaceView> findByName(String nameEn, UUID communityId) {
		return db.selectFrom(PLACES)
			.where(PLACES.NAME_EN.eq(nameEn))
			.and(communityId == null ? PLACES.COMMUNITY_ID.isNull() : PLACES.COMMUNITY_ID.eq(communityId))
			.limit(1)
			.fetchOptional()
			.map(this::withAliases);
	}

	/**
	 * Rider/driver place search over ACTIVE places.
	 *
	 * @param query {@code null} to list without ranking (nearest first when {@code near} is given, else by name)
	 * @param near biases the ranking towards closer places and fills {@code distanceM}
	 */
	public List<Scored> search(String query, Point near, PlaceType type, UUID communityId, int limit) {
		Condition condition = PLACES.STATUS.eq(PlaceStatus.ACTIVE.name()).and(filters(type, communityId, null));
		Field<Double> distance = near == null ? DSL.inline((Double) null, Double.class)
				: DSL.field("ST_Distance({0}, {1}::geography)", Double.class, PLACES.LOCATION,
						DSL.val(near, PLACES.LOCATION.getDataType()));
		Field<Double> score = query == null ? DSL.inline(0.0) : score(query);
		if (query != null) {
			condition = condition.and(matches(query));
		}
		SortField<?>[] order;
		if (query != null && near != null) {
			Field<Double> biased = score.plus(DSL.inline(0.2).div(DSL.inline(1.0).plus(distance.div(1000.0))));
			order = new SortField<?>[] { biased.desc(), PLACES.NAME_EN.asc(), PLACES.ID.asc() };
		}
		else if (query != null) {
			order = new SortField<?>[] { score.desc(), similarity(query).desc(), PLACES.NAME_EN.asc(),
					PLACES.ID.asc() };
		}
		else if (near != null) {
			order = new SortField<?>[] { distance.asc(), PLACES.ID.asc() };
		}
		else {
			order = new SortField<?>[] { PLACES.NAME_EN.asc(), PLACES.ID.asc() };
		}
		var rows = db.select(PLACES.fields())
			.select(distance.as("distance_m"))
			.from(PLACES)
			.where(condition)
			.orderBy(order)
			.limit(limit)
			.fetch();
		List<PlaceView> places = withAliases(rows.map(row -> row.into(PLACES)));
		Map<UUID, PlaceView> byId = places.stream()
			.collect(Collectors.toMap(PlaceView::id, place -> place, (a, b) -> a, LinkedHashMap::new));
		return rows.map(row -> {
			Double metres = row.get("distance_m", Double.class);
			return new Scored(byId.get(row.get(PLACES.ID)), metres == null ? null : (int) Math.round(metres));
		});
	}

	/** Admin list ordered by English name, keyset-paged after {@code (afterName, afterId)}. */
	public List<PlaceView> page(String query, PlaceType type, UUID communityId, PlaceStatus status, String afterName,
			UUID afterId, int limit) {
		Condition condition = filters(type, communityId, status);
		if (query != null) {
			condition = condition.and(matches(query));
		}
		if (afterName != null) {
			condition = condition.and(DSL.row(PLACES.NAME_EN, PLACES.ID).gt(afterName, afterId));
		}
		return withAliases(db.selectFrom(PLACES)
			.where(condition)
			.orderBy(PLACES.NAME_EN, PLACES.ID)
			.limit(limit)
			.fetch());
	}

	public void insert(PlaceView place, UUID complianceCheckedBy) {
		PlacesRecord record = record(place);
		record.setStopComplianceCheckedBy(complianceCheckedBy);
		db.insertInto(PLACES).set(record).execute();
	}

	/** Updates everything but the compliance check, which only {@link #markComplianceChecked} sets. */
	public void update(PlaceView place) {
		PlacesRecord record = record(place);
		record.changed(PLACES.STOP_COMPLIANCE_CHECKED_AT, false);
		db.update(PLACES).set(record).where(PLACES.ID.eq(place.id())).execute();
	}

	public void markComplianceChecked(UUID placeId, Instant at, UUID staffId) {
		db.update(PLACES)
			.set(PLACES.STOP_COMPLIANCE_CHECKED_AT, at)
			.set(PLACES.STOP_COMPLIANCE_CHECKED_BY, staffId)
			.where(PLACES.ID.eq(placeId))
			.execute();
	}

	public void replaceAliases(UUID placeId, List<PlaceAlias> aliases) {
		db.deleteFrom(PLACE_ALIASES).where(PLACE_ALIASES.PLACE_ID.eq(placeId)).execute();
		for (PlaceAlias alias : aliases) {
			db.insertInto(PLACE_ALIASES)
				.set(PLACE_ALIASES.PLACE_ID, placeId)
				.set(PLACE_ALIASES.ALIAS, alias.alias())
				.set(PLACE_ALIASES.LANG, alias.lang())
				.execute();
		}
	}

	private static Condition filters(PlaceType type, UUID communityId, PlaceStatus status) {
		Condition condition = DSL.noCondition();
		if (type != null) {
			condition = condition.and(PLACES.PLACE_TYPE.eq(type.name()));
		}
		if (communityId != null) {
			condition = condition.and(PLACES.COMMUNITY_ID.eq(communityId));
		}
		if (status != null) {
			condition = condition.and(PLACES.STATUS.eq(status.name()));
		}
		return condition;
	}

	/** A name or alias contains the query, or resembles it closely enough. */
	private static Condition matches(String query) {
		Condition aliasContains = DSL.exists(DSL.selectOne()
			.from(PLACE_ALIASES)
			.where(PLACE_ALIASES.PLACE_ID.eq(PLACES.ID))
			.and(PLACE_ALIASES.ALIAS.containsIgnoreCase(query)));
		return PLACES.NAME_EN.containsIgnoreCase(query)
			.or(PLACES.NAME_AM.containsIgnoreCase(query))
			.or(aliasContains)
			.or(trigramScore(query).ge(MIN_SCORE));
	}

	/** Best trigram score over names and aliases, plus 0.3 when one of them contains the query. */
	private static Field<Double> score(String query) {
		Field<Double> contains = DSL.when(PLACES.NAME_EN.containsIgnoreCase(query)
			.or(PLACES.NAME_AM.containsIgnoreCase(query))
			.or(DSL.exists(DSL.selectOne()
				.from(PLACE_ALIASES)
				.where(PLACE_ALIASES.PLACE_ID.eq(PLACES.ID))
				.and(PLACE_ALIASES.ALIAS.containsIgnoreCase(query)))), DSL.inline(0.3))
			.else_(DSL.inline(0.0));
		return trigramScore(query).plus(contains);
	}

	private static Field<Double> trigramScore(String query) {
		Field<Double> aliasScore = DSL.field(DSL.select(DSL.max(wordSimilarity(query, PLACE_ALIASES.ALIAS)))
			.from(PLACE_ALIASES)
			.where(PLACE_ALIASES.PLACE_ID.eq(PLACES.ID)));
		return DSL.greatest(wordSimilarity(query, PLACES.NAME_EN), wordSimilarity(query, PLACES.NAME_AM),
				DSL.coalesce(aliasScore, DSL.inline(0.0)));
	}

	/** Whole-string similarity: among equal word scores, prefers names that are the query rather than contain it. */
	private static Field<Double> similarity(String query) {
		return DSL.greatest(DSL.field("similarity({0}, {1})", Double.class, DSL.val(query), PLACES.NAME_EN),
				DSL.field("similarity({0}, {1})", Double.class, DSL.val(query), PLACES.NAME_AM));
	}

	private static Field<Double> wordSimilarity(String query, Field<String> text) {
		return DSL.field("word_similarity({0}, {1})", Double.class, DSL.val(query), text);
	}

	private PlaceView withAliases(PlacesRecord row) {
		return withAliases(List.of(row)).getFirst();
	}

	private List<PlaceView> withAliases(List<PlacesRecord> rows) {
		if (rows.isEmpty()) {
			return List.of();
		}
		Map<UUID, List<PlaceAlias>> aliases = db.selectFrom(PLACE_ALIASES)
			.where(PLACE_ALIASES.PLACE_ID.in(rows.stream().map(PlacesRecord::getId).toList()))
			.orderBy(PLACE_ALIASES.LANG, PLACE_ALIASES.ALIAS)
			.fetch()
			.stream()
			.collect(Collectors.groupingBy(alias -> alias.getPlaceId(),
					Collectors.mapping(alias -> new PlaceAlias(alias.getAlias(), alias.getLang()),
							Collectors.toList())));
		return rows.stream().map(row -> toView(row, aliases.getOrDefault(row.getId(), List.of()))).toList();
	}

	private PlacesRecord record(PlaceView place) {
		PlacesRecord record = db.newRecord(PLACES);
		record.setId(place.id())
			.setPlaceType(place.type().name())
			.setCommunityId(place.communityId())
			.setNameEn(place.nameEn())
			.setNameAm(place.nameAm())
			.setInstructionsEn(place.instructionsEn())
			.setInstructionsAm(place.instructionsAm())
			.setSubcity(place.subcity())
			.setWoreda(place.woreda())
			.setLocation(place.location().toPoint())
			.setPickupAllowed(place.pickupAllowed())
			.setDropoffAllowed(place.dropoffAllowed())
			.setStopComplianceCheckedAt(place.complianceCheckedAt())
			.setStatus(place.status().name());
		return record;
	}

	private static PlaceView toView(PlacesRecord row, List<PlaceAlias> aliases) {
		return new PlaceView(row.getId(), PlaceType.valueOf(row.getPlaceType()), row.getCommunityId(),
				row.getNameEn(), row.getNameAm(), row.getInstructionsEn(), row.getInstructionsAm(), row.getSubcity(),
				row.getWoreda(), LatLng.of(row.getLocation()), row.getPickupAllowed(), row.getDropoffAllowed(),
				row.getStopComplianceCheckedAt(), PlaceStatus.valueOf(row.getStatus()), aliases);
	}

	/** @param distanceM straight-line metres from the search point, or {@code null} */
	public record Scored(PlaceView place, Integer distanceM) {
	}

}
