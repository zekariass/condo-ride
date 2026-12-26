package com.condoride.api.passenger.application;

import java.time.Clock;
import java.time.Instant;
import java.time.LocalTime;
import java.util.Collection;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.function.IntPredicate;

import com.condoride.api.geo.application.PlaceCatalog;
import com.condoride.api.passenger.application.SavedRouteCommands.NewSavedRoute;
import com.condoride.api.passenger.application.SavedRouteCommands.SavedRoutePatch;
import com.condoride.api.passenger.infrastructure.SavedRouteStore;
import com.condoride.api.platform.id.Ids;
import com.condoride.api.platform.web.problem.ApiException;
import com.condoride.api.platform.web.problem.ErrorCode;
import com.condoride.api.platform.web.problem.FieldErrors;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

/**
 * Saved routes and route alerts (API specification §3.4): their rules, and which alerts a ride may concern. Whether it
 * really suits one is for the search engine to say (technical design §9.6).
 */
@Service
public class SavedRoutes {

	static final int MOST = 20;

	private final SavedRouteStore store;

	private final PlaceCatalog places;

	private final Clock clock;

	SavedRoutes(SavedRouteStore store, PlaceCatalog places, Clock clock) {
		this.store = store;
		this.places = places;
		this.clock = clock;
	}

	/** Oldest first. */
	public List<SavedRoute> list(UUID userId) {
		return store.list(userId);
	}

	public SavedRoute get(UUID userId, UUID id) {
		return store.find(id)
			.filter(route -> route.userId().equals(userId))
			.orElseThrow(() -> new ApiException(ErrorCode.NOT_FOUND));
	}

	/** @param defaultWalkMeters for a request that names none */
	@Transactional
	public SavedRoute create(UUID userId, NewSavedRoute request, int defaultWalkMeters) {
		SavedRoute route = new SavedRoute(Ids.newId(), userId, request.originPlaceId(), request.destinationPlaceId(),
				request.daysOfWeek(), LocalTime.parse(request.windowStart()), LocalTime.parse(request.windowEnd()),
				pick(request.seats(), 1), pick(request.maxWalkMeters(), defaultWalkMeters),
				pick(request.alertsEnabled(), true), clock.instant(), 0);
		check(route, true, true);
		store.lockUser(userId);
		requireNew(route);
		if (store.count(userId) >= MOST) {
			throw new ApiException(ErrorCode.INVALID_STATE, "problem.savedRoute.tooMany", MOST);
		}
		store.insert(route);
		return get(userId, route.id());
	}

	/** @param versionMatches from {@code If-Match}; {@code null}: no precondition */
	@Transactional
	public SavedRoute update(UUID userId, UUID id, IntPredicate versionMatches, SavedRoutePatch patch) {
		store.lockUser(userId);
		SavedRoute before = get(userId, id);
		if (versionMatches != null && !versionMatches.test(before.version())) {
			throw new ApiException(ErrorCode.PRECONDITION_FAILED);
		}
		SavedRoute after = new SavedRoute(id, userId, pick(patch.originPlaceId(), before.originPlaceId()),
				pick(patch.destinationPlaceId(), before.destinationPlaceId()),
				pick(patch.daysOfWeek(), before.daysOfWeek()), time(patch.windowStart(), before.windowStart()),
				time(patch.windowEnd(), before.windowEnd()), pick(patch.seats(), before.seats()),
				pick(patch.maxWalkMeters(), before.maxWalkMeters()), pick(patch.alertsEnabled(), before.alertsEnabled()),
				before.createdAt(), before.version() + 1);
		// Only new ends: an alert between places that are closed by now can still be turned off.
		check(after, !after.originPlaceId().equals(before.originPlaceId()),
				!after.destinationPlaceId().equals(before.destinationPlaceId()));
		requireNew(after);
		store.update(after, clock.instant());
		return after;
	}

	/** Nothing happens when it is gone already, or somebody else's. */
	@Transactional
	public void delete(UUID userId, UUID id) {
		store.delete(userId, id);
	}

	// ------------------------------------------------------------------------------------------------ alerts

	public Optional<SavedRoute> find(UUID id) {
		return store.find(id);
	}

	/**
	 * Enabled alerts from one of these places to another, on a day and with a window that a pickup between {@code from}
	 * and {@code to} could suit: a first choice, to be checked with {@link SavedRoute#wants}. In the order of the ids.
	 *
	 * @param after the last id of the previous page, or {@code null}
	 */
	public List<SavedRoute> alerts(Collection<UUID> originPlaceIds, Collection<UUID> destinationPlaceIds, Instant from,
			Instant to, UUID after, int limit) {
		return originPlaceIds.isEmpty() || destinationPlaceIds.isEmpty() ? List.of()
				: store.alerts(originPlaceIds, destinationPlaceIds, from, to, after, limit);
	}

	/** Every enabled alert, in the order of the ids. @param after the last id of the previous page, or {@code null} */
	public List<SavedRoute> allAlerts(UUID after, int limit) {
		return store.allAlerts(after, limit);
	}

	/** Those that still exist and are enabled. They cannot be deleted before the transaction ends. */
	@Transactional(propagation = Propagation.MANDATORY)
	public Set<UUID> keepEnabled(Collection<UUID> ids) {
		return ids.isEmpty() ? Set.of() : store.keepEnabled(ids);
	}

	// ------------------------------------------------------------------------------------------------ rules

	private void check(SavedRoute route, boolean newOrigin, boolean newDestination) {
		FieldErrors errors = new FieldErrors();
		if (route.originPlaceId().equals(route.destinationPlaceId())) {
			errors.add("destinationPlaceId", "must differ from the origin");
		}
		if (!route.windowEnd().isAfter(route.windowStart())) {
			errors.add("windowEnd", "must be after the start");
		}
		if (newOrigin && places.locate(route.originPlaceId()).isEmpty()) {
			errors.add("originPlaceId", "unknown place");
		}
		if (newDestination && places.locate(route.destinationPlaceId()).isEmpty()) {
			errors.add("destinationPlaceId", "unknown place");
		}
		errors.throwIfAny();
	}

	/** The user is locked, so two requests at the same moment cannot both pass. */
	private void requireNew(SavedRoute route) {
		if (store.hasSame(route)) {
			throw new ApiException(ErrorCode.INVALID_STATE, "problem.savedRoute.duplicate");
		}
	}

	private static LocalTime time(String change, LocalTime current) {
		return change == null ? current : LocalTime.parse(change);
	}

	private static <T> T pick(T change, T current) {
		return change != null ? change : current;
	}

}
