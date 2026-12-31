package com.condoride.api.ride.application;

import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.Set;
import java.util.UUID;

import com.condoride.api.driver.application.PublishEligibility;
import com.condoride.api.driver.application.PublishEligibility.Eligibility;
import com.condoride.api.geo.application.RouteCatalog;
import com.condoride.api.geo.application.RouteCatalog.RouteVersion;
import com.condoride.api.geo.application.RouteCatalog.Stop;
import com.condoride.api.platform.time.TimeConfig;
import com.condoride.api.platform.web.problem.ApiException;
import com.condoride.api.platform.web.problem.ErrorCode;
import com.condoride.api.ride.application.PublishRules.Policy;
import com.condoride.api.ride.application.RideCommands.ServiceLocation;
import com.condoride.api.ride.application.RidePublisher.Offer;
import com.condoride.api.ride.application.RideTypes.ScheduleStatus;
import com.condoride.api.ride.infrastructure.RideStore;
import com.condoride.api.ride.infrastructure.ScheduleStore;
import com.condoride.jooq.ride.tables.records.RecurringSchedulesRecord;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import org.springframework.stereotype.Component;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * Publishes the rides of recurring schedules for the coming days (technical design §11.2). Each day has its own
 * transaction and is published at most once, so a round can be repeated, overlap with another one or resume after a
 * crash. A day that breaks a publish rule is skipped, its reason is kept on the schedule, and the next round tries it
 * again: the driver may have renewed a document or cancelled the ride in the way.
 */
@Component
class ScheduleGenerator {

	private static final Logger log = LoggerFactory.getLogger(ScheduleGenerator.class);

	private final ScheduleStore schedules;

	private final RideStore rides;

	private final PublishEligibility eligibility;

	private final RouteCatalog routes;

	private final PublishRules rules;

	private final RidePublisher publisher;

	private final RideProperties properties;

	private final TransactionTemplate tx;

	private final Clock clock;

	ScheduleGenerator(ScheduleStore schedules, RideStore rides, PublishEligibility eligibility, RouteCatalog routes,
			PublishRules rules, RidePublisher publisher, RideProperties properties, TransactionTemplate tx, Clock clock) {
		this.schedules = schedules;
		this.rides = rides;
		this.eligibility = eligibility;
		this.routes = routes;
		this.rules = rules;
		this.publisher = publisher;
		this.properties = properties;
		this.tx = tx;
		this.clock = clock;
	}

	/** Every active schedule. */
	void run() {
		int published = 0;
		for (UUID id : schedules.activeIds()) {
			try {
				published += generate(id);
			}
			catch (RuntimeException ex) {
				log.error("Could not generate rides of schedule {}", id, ex);
			}
		}
		if (published > 0) {
			log.info("Recurring schedules: {} rides published", published);
		}
	}

	/**
	 * Today and the following {@code generationDays} days in Addis Ababa. Must not run inside a transaction.
	 *
	 * @return the number of rides published
	 */
	int generate(UUID scheduleId) {
		RecurringSchedulesRecord schedule = schedules.find(scheduleId).orElseThrow();
		LocalDate today = rules.today();
		Set<LocalDate> existing = rides.occurrences(scheduleId, today);
		int published = 0;
		String firstSkip = null;
		for (LocalDate day = today; !day.isAfter(today.plusDays(properties.generationDays())); day = day.plusDays(1)) {
			if (existing.contains(day) || !due(schedule, day)) {
				continue;
			}
			String skipped = null;
			try {
				published += publish(schedule, day) ? 1 : 0;
			}
			catch (ApiException ex) {
				skipped = ex.code().name();
			}
			catch (RuntimeException ex) {
				skipped = ErrorCode.INTERNAL_ERROR.name();
				log.error("Could not publish the ride of schedule {} on {}", scheduleId, day, ex);
			}
			firstSkip = firstSkip == null ? skipped : firstSkip;
		}
		schedules.setLastSkipReason(scheduleId, firstSkip);
		return published;
	}

	/** @return {@code false} when there was nothing to publish any more */
	private boolean publish(RecurringSchedulesRecord unlocked, LocalDate day) {
		return Boolean.TRUE.equals(tx.execute(status -> {
			// Driver and vehicle never change; everything else is read again below, under the locks.
			Eligibility locked = eligibility.lockAndCheck(unlocked.getDriverId(), unlocked.getVehicleId(), day);
			RecurringSchedulesRecord schedule = schedules.lock(unlocked.getId()).orElseThrow();
			if (!due(schedule, day) || rides.hasOccurrence(schedule.getId(), day)) {
				return false;
			}
			List<ServiceLocation> chosen = chosen(schedule.getId());
			JourneyPlan plan = rules.plan(locked, route(schedule, chosen), departure(schedule, day),
					schedule.getSeatsOffered(), chosen);
			publisher.publish(schedule.getDriverId(), plan,
					new Offer(schedule.getCashAllowed(), schedule.getDigitalAllowed(),
							schedule.getEnRouteBookingEnabled(), schedule.getBlockPickupEnabled(),
							schedule.getBookingCutoffMinutes(), Policy.GUARANTEED,
							schedule.getId(), day));
			return true;
		}));
	}

	/** Active, a chosen weekday within the validity, and not departed already. */
	private boolean due(RecurringSchedulesRecord schedule, LocalDate day) {
		return ScheduleStatus.ACTIVE.name().equals(schedule.getStatus())
				&& DriverRideViews.runsOn(schedule.getDaysOfWeek(), day.getDayOfWeek())
				&& !day.isBefore(schedule.getValidFrom())
				&& (schedule.getValidUntil() == null || !day.isAfter(schedule.getValidUntil()))
				&& departure(schedule, day).isAfter(clock.instant());
	}

	private static Instant departure(RecurringSchedulesRecord schedule, LocalDate day) {
		return day.atTime(schedule.getDepartureLocalTime()).atZone(TimeConfig.ADDIS_ABABA).toInstant();
	}

	/** @return {@code null} when the driver left it to the route */
	private List<ServiceLocation> chosen(UUID scheduleId) {
		List<ServiceLocation> locations = schedules.locations(scheduleId)
			.stream()
			.map(row -> new ServiceLocation(row.getPlaceId(), row.getPickupEnabled(), row.getDropoffEnabled(),
					row.getIsInitialCollection()))
			.toList();
		return locations.isEmpty() ? null : locations;
	}

	/** The route's current version, as long as every place the driver chose is still on it. */
	private RouteVersion route(RecurringSchedulesRecord schedule, List<ServiceLocation> chosen) {
		RouteVersion route = routes.find(schedule.getRouteVersionId()).orElseThrow();
		if (route.current()) {
			return route;
		}
		RouteVersion current = routes.current(route.route().id()).orElse(route);
		List<UUID> places = current.stops().stream().map(Stop::placeId).toList();
		if (chosen != null && !places.containsAll(chosen.stream().map(ServiceLocation::placeId).toList())) {
			throw new ApiException(ErrorCode.ROUTE_INCOMPATIBLE, "problem.ride.routeChanged");
		}
		return current;
	}

}
