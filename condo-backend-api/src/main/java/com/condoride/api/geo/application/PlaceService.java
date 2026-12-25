package com.condoride.api.geo.application;

import java.time.Clock;
import java.time.Instant;
import java.util.Collection;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;

import com.condoride.api.admin.application.AuditTrail;
import com.condoride.api.geo.application.GeoCommands.AliasInput;
import com.condoride.api.geo.application.GeoCommands.NewPlace;
import com.condoride.api.geo.application.GeoCommands.PlaceChanges;
import com.condoride.api.geo.application.PlaceView.PlaceAlias;
import com.condoride.api.geo.domain.GeoTypes.PlaceStatus;
import com.condoride.api.geo.domain.GeoTypes.PlaceType;
import com.condoride.api.geo.infrastructure.CommunityStore;
import com.condoride.api.geo.infrastructure.PlaceStore;
import com.condoride.api.geo.infrastructure.RouteStore;
import com.condoride.api.platform.id.Ids;
import com.condoride.api.platform.web.paging.CursorPage;
import com.condoride.api.platform.web.paging.Cursors;
import com.condoride.api.platform.web.problem.ApiException;
import com.condoride.api.platform.web.problem.ErrorCode;
import com.condoride.api.platform.web.problem.FieldErrors;
import org.locationtech.jts.geom.Point;

import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * Places (hubs, landmarks, destinations, stops) with bilingual names and aliases, and the stop compliance check
 * (REG-04) that must pass before a place may allow pickup.
 */
@Service
public class PlaceService {

	public static final int MAX_QUERY_LENGTH = 100;

	private final PlaceStore places;

	private final CommunityStore communities;

	private final RouteStore routes;

	private final AuditTrail audit;

	private final TransactionTemplate tx;

	private final Clock clock;

	PlaceService(PlaceStore places, CommunityStore communities, RouteStore routes, AuditTrail audit,
			TransactionTemplate tx, Clock clock) {
		this.places = places;
		this.communities = communities;
		this.routes = routes;
		this.audit = audit;
		this.tx = tx;
		this.clock = clock;
	}

	/**
	 * Rider/driver search ({@code GET /v1/places}): ACTIVE places whose English or Amharic name or an alias
	 * (including transliterations such as "Megenagna") resembles {@code query}, best match first.
	 */
	public List<PlaceMatch> search(String query, LatLng near, PlaceType type, UUID communityId, Integer limit) {
		Point point = near == null ? null : near.toPoint();
		return places.search(normaliseQuery(query), point, type, communityId, Cursors.limit(limit))
			.stream()
			.map(scored -> PlaceMatch.of(scored.place(), scored.distanceM()))
			.toList();
	}

	/** Admin list ({@code GET /admin/v1/places}), by English name, cursor-paged. */
	public CursorPage<PlaceView> page(String query, PlaceType type, UUID communityId, PlaceStatus status,
			String cursor, Integer limit) {
		int size = Cursors.limit(limit);
		String afterName = null;
		UUID afterId = null;
		if (cursor != null && !cursor.isBlank()) {
			List<String> parts = Cursors.decode(cursor, 2);
			afterName = parts.get(0);
			try {
				afterId = UUID.fromString(parts.get(1));
			}
			catch (IllegalArgumentException ex) {
				throw new ApiException(ErrorCode.VALIDATION_FAILED, "problem.cursor.invalid");
			}
		}
		List<PlaceView> rows = places.page(normaliseQuery(query), type, communityId, status, afterName, afterId,
				size + 1);
		if (rows.size() <= size) {
			return CursorPage.last(rows);
		}
		List<PlaceView> items = rows.subList(0, size);
		PlaceView last = items.getLast();
		return new CursorPage<>(items, Cursors.encode(last.nameEn(), last.id().toString()));
	}

	public PlaceView get(UUID id) {
		return places.find(id).orElseThrow(() -> new ApiException(ErrorCode.NOT_FOUND));
	}

	/** Places by id, whatever their status; unknown ids are left out. */
	public Map<UUID, PlaceView> findAll(Collection<UUID> ids) {
		return places.findAll(ids);
	}

	/** English names by place id, whatever the place's status; unknown ids are left out. For other modules' staff views. */
	public Map<UUID, String> namesEn(Collection<UUID> ids) {
		return places.findAll(ids)
			.values()
			.stream()
			.collect(Collectors.toMap(PlaceView::id, PlaceView::nameEn));
	}

	public PlaceView create(Actor actor, NewPlace request) {
		FieldErrors errors = new FieldErrors();
		boolean dropoff = request.dropoffAllowed() == null || request.dropoffAllowed();
		if (request.pickupAllowed()) {
			errors.add("pickupAllowed", "run the stop compliance check before allowing pickup");
		}
		else if (!dropoff) {
			errors.add("dropoffAllowed", "a place must allow pickup or drop-off");
		}
		List<PlaceAlias> aliases = aliases(request.aliases() == null ? List.of() : request.aliases(), "aliases",
				errors);
		errors.throwIfAny();
		PlaceView place = new PlaceView(Ids.newId(), request.type(), request.communityId(), request.nameEn().strip(),
				request.nameAm().strip(), Strings.trimToNull(request.instructionsEn()),
				Strings.trimToNull(request.instructionsAm()), Strings.trimToNull(request.subcity()),
				Strings.trimToNull(request.woreda()), request.location(), false, dropoff, null,
				request.status() == null ? PlaceStatus.ACTIVE : request.status(), aliases);
		return tx.execute(status -> {
			requireCommunity(place.communityId());
			places.insert(place, null);
			places.replaceAliases(place.id(), aliases);
			audit.record(actor.entry("GEO_PLACE_CREATED", "PLACE", place.id()).after(place));
			return place;
		});
	}

	/**
	 * Changes a place. It cannot leave ACTIVE, or lose a permission, while the current version of an ACTIVE route
	 * relies on it. The place row is locked before the routes are read, and {@link RouteService} locks the places
	 * before it activates a route or adds a version, so whichever change comes second sees the first.
	 */
	public PlaceView update(Actor actor, UUID id, PlaceChanges changes) {
		UUID newCommunity = changes.communityId() == null || changes.communityId().isEmpty() ? null
				: UUID.fromString(changes.communityId());
		return tx.execute(status -> {
			PlaceView before = places.lock(id).orElseThrow(() -> new ApiException(ErrorCode.NOT_FOUND));
			PlaceView after = new PlaceView(id, changes.type() == null ? before.type() : changes.type(),
					changes.communityId() == null ? before.communityId() : newCommunity,
					Strings.orStripped(changes.nameEn(), before.nameEn()),
					Strings.orStripped(changes.nameAm(), before.nameAm()),
					Strings.orStripped(changes.instructionsEn(), before.instructionsEn()),
					Strings.orStripped(changes.instructionsAm(), before.instructionsAm()),
					Strings.orStripped(changes.subcity(), before.subcity()),
					Strings.orStripped(changes.woreda(), before.woreda()),
					changes.location() == null ? before.location() : changes.location(),
					changes.pickupAllowed() == null ? before.pickupAllowed() : changes.pickupAllowed(),
					changes.dropoffAllowed() == null ? before.dropoffAllowed() : changes.dropoffAllowed(),
					before.complianceCheckedAt(), changes.status() == null ? before.status() : changes.status(),
					before.aliases());
			FieldErrors errors = new FieldErrors();
			if (after.pickupAllowed() && after.complianceCheckedAt() == null) {
				errors.add("pickupAllowed", "run the stop compliance check before allowing pickup");
			}
			if (!after.pickupAllowed() && !after.dropoffAllowed()) {
				errors.add("dropoffAllowed", "a place must allow pickup or drop-off");
			}
			errors.throwIfAny();
			requireCommunity(newCommunity);
			requireNotNeededByRoutes(before, after);
			places.update(after);
			audit.record(actor.entry("GEO_PLACE_UPDATED", "PLACE", id).before(before).after(after));
			return after;
		});
	}

	/** Replaces the whole alias set ({@code PUT /admin/v1/places/{id}/aliases}). */
	public PlaceView replaceAliases(Actor actor, UUID id, List<AliasInput> input) {
		FieldErrors errors = new FieldErrors();
		List<PlaceAlias> aliases = aliases(input, "aliases", errors);
		errors.throwIfAny();
		return tx.execute(status -> {
			PlaceView before = places.lock(id).orElseThrow(() -> new ApiException(ErrorCode.NOT_FOUND));
			places.replaceAliases(id, aliases);
			PlaceView after = before.withAliases(places.find(id).orElseThrow().aliases());
			audit.record(actor.entry("GEO_PLACE_ALIASES_REPLACED", "PLACE", id)
				.before(before.aliases())
				.after(after.aliases()));
			return after;
		});
	}

	/**
	 * Records that the place passed the stop compliance check (REG-04), so it may allow pickup. The note goes into
	 * the audit log as the reason.
	 */
	public PlaceView checkCompliance(Actor actor, UUID id, String note) {
		Instant now = clock.instant();
		return tx.execute(status -> {
			PlaceView before = places.lock(id).orElseThrow(() -> new ApiException(ErrorCode.NOT_FOUND));
			places.markComplianceChecked(id, now, actor.staffId());
			PlaceView after = places.find(id).orElseThrow();
			audit.record(actor.entry("GEO_PLACE_COMPLIANCE_CHECKED", "PLACE", id)
				.before(before)
				.after(after)
				.reason(Strings.trimToNull(note)));
			return after;
		});
	}

	private void requireNotNeededByRoutes(PlaceView before, PlaceView after) {
		boolean leavesService = after.status() != before.status() && after.status() != PlaceStatus.ACTIVE;
		boolean losesPickup = before.pickupAllowed() && !after.pickupAllowed();
		boolean losesDropoff = before.dropoffAllowed() && !after.dropoffAllowed();
		if (!leavesService && !losesPickup && !losesDropoff) {
			return;
		}
		// Taken after the place lock: a version committed while this request waited is already in effect.
		List<String> codes = routes.activeRouteCodesUsing(before.id(), leavesService, losesPickup, losesDropoff,
				clock.instant());
		if (!codes.isEmpty()) {
			throw new ApiException(ErrorCode.INVALID_STATE, "problem.place.usedByRoutes", String.join(", ", codes));
		}
	}

	private void requireCommunity(UUID communityId) {
		if (communityId != null && !communities.exists(communityId)) {
			throw FieldErrors.of("communityId", "unknown community");
		}
	}

	private static List<PlaceAlias> aliases(List<AliasInput> input, String field, FieldErrors errors) {
		Set<String> seen = new HashSet<>();
		List<PlaceAlias> aliases = new java.util.ArrayList<>();
		for (int i = 0; i < input.size(); i++) {
			AliasInput alias = input.get(i);
			if (alias == null) {
				errors.add(field + "[" + i + "]", "must not be null");
				continue;
			}
			String text = alias.alias().strip();
			if (!seen.add(text)) {
				errors.add(field + "[" + i + "].alias", "repeated alias");
				continue;
			}
			aliases.add(new PlaceAlias(text, alias.lang()));
		}
		return List.copyOf(aliases);
	}

	/** Trims and collapses spaces; {@code null} for a blank query; at most {@link #MAX_QUERY_LENGTH} characters. */
	static String normaliseQuery(String query) {
		if (query == null) {
			return null;
		}
		String normalised = query.strip().replaceAll("\\s+", " ");
		if (normalised.isEmpty()) {
			return null;
		}
		return normalised.length() > MAX_QUERY_LENGTH ? normalised.substring(0, MAX_QUERY_LENGTH) : normalised;
	}

}
