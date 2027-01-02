package com.condoride.api.ride.application;

import java.time.Clock;
import java.time.DayOfWeek;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalTime;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.UUID;

import com.condoride.api.driver.application.PublishEligibility;
import com.condoride.api.fleet.application.Vehicles;
import com.condoride.api.fleet.application.Vehicles.VehicleView;
import com.condoride.api.geo.application.RouteCatalog;
import com.condoride.api.geo.application.RouteCatalog.RouteVersion;
import com.condoride.api.platform.id.Ids;
import com.condoride.api.platform.web.problem.ApiException;
import com.condoride.api.platform.web.problem.ErrorCode;
import com.condoride.api.platform.web.problem.FieldErrors;
import com.condoride.api.ride.application.JourneyPlan.Location;
import com.condoride.api.ride.application.RideCommands.NewSchedule;
import com.condoride.api.ride.application.RideCommands.SchedulePatch;
import com.condoride.api.ride.application.RideCommands.ServiceLocation;
import com.condoride.api.ride.application.RideEvents.ScheduleEnded;
import com.condoride.api.ride.application.RideTypes.ScheduleStatus;
import com.condoride.api.ride.application.RideViews.Schedule;
import com.condoride.api.ride.application.RideViews.SchedulePair;
import com.condoride.api.ride.infrastructure.ScheduleStore;
import com.condoride.jooq.ride.tables.records.RecurringScheduleLocationsRecord;
import com.condoride.jooq.ride.tables.records.RecurringSchedulesRecord;

import org.springframework.context.ApplicationEventPublisher;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * A driver's weekly schedules (product requirements §11.1). Creating or changing one publishes the rides of the coming
 * days at once; {@link ScheduleGenerationJob} keeps adding the following ones. Rides that exist already never change
 * with their schedule. Somebody else's schedule is {@code NOT_FOUND}.
 */
@Service
public class RecurringSchedules {

	private final PublishEligibility eligibility;

	private final RouteCatalog routes;

	private final Vehicles vehicles;

	private final PublishRules rules;

	private final ScheduleGenerator generator;

	private final ScheduleStore schedules;

	private final DriverRideViews views;

	private final TransactionTemplate tx;

	private final ApplicationEventPublisher events;

	private final Clock clock;

	RecurringSchedules(PublishEligibility eligibility, RouteCatalog routes, Vehicles vehicles, PublishRules rules,
			ScheduleGenerator generator, ScheduleStore schedules, DriverRideViews views, TransactionTemplate tx,
			ApplicationEventPublisher events, Clock clock) {
		this.eligibility = eligibility;
		this.routes = routes;
		this.vehicles = vehicles;
		this.rules = rules;
		this.generator = generator;
		this.schedules = schedules;
		this.views = views;
		this.tx = tx;
		this.events = events;
		this.clock = clock;
	}

	/** Not in a transaction of the caller: every generated ride has its own. */
	public SchedulePair create(UUID driverId, NewSchedule request) {
		boolean cash = rules.takesCash(request.paymentMethods());
		int cutoff = rules.bookingCutoffMinutes(request.bookingCutoffMinutes());
		LocalDate today = rules.today();
		LocalDate validFrom = request.validFrom() == null ? today : request.validFrom();
		FieldErrors errors = new FieldErrors();
		if (validFrom.isBefore(today)) {
			errors.add("validFrom", "must not be in the past");
		}
		if (request.validUntil() != null && request.validUntil().isBefore(validFrom)) {
			errors.add("validUntil", "must not be before validFrom");
		}
		errors.throwIfAny();
		VehicleView vehicle = rules.requireEligible(eligibility.check(driverId, request.vehicleId(), validFrom));
		rules.requireSeats(vehicle, request.seatsOffered());

		RecurringSchedulesRecord template = new RecurringSchedulesRecord().setDriverId(driverId)
			.setVehicleId(vehicle.id())
			.setDaysOfWeek(DriverRideViews.mask(request.daysOfWeek()))
			.setSeatsOffered(request.seatsOffered().shortValue())
			.setCashAllowed(cash)
			.setDigitalAllowed(true)
			.setEnRouteBookingEnabled(!Boolean.FALSE.equals(request.enRouteBookingEnabled()))
			.setBlockPickupEnabled(Boolean.TRUE.equals(request.blockPickupEnabled()))
			.setBookingCutoffMinutes((short) cutoff)
			.setValidFrom(validFrom)
			.setValidUntil(request.validUntil())
			.setStatus(ScheduleStatus.ACTIVE.name());
		RecurringSchedulesRecord outbound = row(template, request.routeVersionId(), request.departureTime());
		RecurringSchedulesRecord returning = request.returnTrip() == null ? null
				: row(template, request.returnTrip().routeVersionId(), request.returnTrip().departureTime());
		List<RecurringScheduleLocationsRecord> chosen = locations(outbound, request.serviceLocations());

		tx.executeWithoutResult(status -> {
			schedules.insert(outbound, chosen);
			if (returning != null) {
				schedules.insert(returning, List.of());
				schedules.pair(outbound.getId(), returning.getId());
			}
		});
		generator.generate(outbound.getId());
		if (returning != null) {
			generator.generate(returning.getId());
		}
		return new SchedulePair(get(driverId, outbound.getId()),
				returning == null ? null : get(driverId, returning.getId()));
	}

	private RecurringSchedulesRecord row(RecurringSchedulesRecord template, UUID routeVersionId, String departureTime) {
		RouteVersion route = routes.find(routeVersionId).orElse(null);
		rules.requireUsable(route);
		RecurringSchedulesRecord row = new RecurringSchedulesRecord();
		row.from(template);
		Instant now = clock.instant().truncatedTo(ChronoUnit.MICROS);
		row.setId(Ids.newId())
			.setRouteVersionId(routeVersionId)
			.setDepartureLocalTime(LocalTime.parse(departureTime))
			.setTimezone("Africa/Addis_Ababa")
			.setCreatedAt(now)
			.setUpdatedAt(now)
			.setVersion(0);
		requireServiceHours(route, row);
		return row;
	}

	/** Checked like a ride's; an empty result means every location of the route, also of its later versions. */
	private List<RecurringScheduleLocationsRecord> locations(RecurringSchedulesRecord schedule,
			List<ServiceLocation> chosen) {
		if (chosen == null) {
			return List.of();
		}
		List<Location> checked = rules.locations(routes.find(schedule.getRouteVersionId()).orElseThrow(), chosen);
		return checked.stream()
			.map(location -> new RecurringScheduleLocationsRecord().setScheduleId(schedule.getId())
				.setPlaceId(location.stop().placeId())
				.setPickupEnabled(location.pickup())
				.setDropoffEnabled(location.dropoff())
				.setIsInitialCollection(location.initialCollection()))
			.toList();
	}

	/** Oldest first. */
	public List<Schedule> list(UUID driverId) {
		return views.schedules(schedules.ofDriver(driverId));
	}

	public Schedule get(UUID driverId, UUID scheduleId) {
		return schedules.find(scheduleId)
			.filter(row -> row.getDriverId().equals(driverId))
			.map(views::schedule)
			.orElseThrow(RecurringSchedules::notFound);
	}

	/** {@code INVALID_STATE} once ENDED. Not in a transaction of the caller, as {@link #create}. */
	public Schedule change(UUID driverId, UUID scheduleId, SchedulePatch patch) {
		boolean active = Boolean.TRUE.equals(tx.execute(status -> {
			RecurringSchedulesRecord row = schedules.lock(scheduleId)
				.filter(schedule -> schedule.getDriverId().equals(driverId))
				.orElseThrow(RecurringSchedules::notFound);
			ScheduleStatus current = ScheduleStatus.valueOf(row.getStatus());
			if (current == ScheduleStatus.ENDED) {
				throw new ApiException(ErrorCode.INVALID_STATE, "problem.ride.scheduleEnded");
			}
			ScheduleStatus target = patch.status() == null ? current : patch.status();
			if (current == ScheduleStatus.PAUSED && target == ScheduleStatus.ACTIVE) {
				LocalDate today = rules.today();
				rules.requireEligible(eligibility.check(driverId, row.getVehicleId(),
						row.getValidFrom().isAfter(today) ? row.getValidFrom() : today));
			}
			row.setStatus(target.name());
			if (patch.seatsOffered() != null) {
				rules.requireSeats(vehicles.find(row.getVehicleId()).orElseThrow(), patch.seatsOffered());
				row.setSeatsOffered(patch.seatsOffered().shortValue());
			}
			if (patch.daysOfWeek() != null || patch.departureTime() != null) {
				if (patch.daysOfWeek() != null) {
					row.setDaysOfWeek(DriverRideViews.mask(patch.daysOfWeek()));
				}
				if (patch.departureTime() != null) {
					row.setDepartureLocalTime(LocalTime.parse(patch.departureTime()));
				}
				requireServiceHours(routes.find(row.getRouteVersionId()).orElseThrow(), row);
			}
			if (patch.validUntil() != null) {
				if (patch.validUntil().isBefore(row.getValidFrom())) {
					throw FieldErrors.of("validUntil", "must not be before validFrom");
				}
				row.setValidUntil(patch.validUntil());
			}
			Instant now = clock.instant();
			schedules.update(row, now);
			if (target == ScheduleStatus.ENDED) {
				events.publishEvent(new ScheduleEnded(Ids.newId(), scheduleId, driverId, now));
			}
			return target == ScheduleStatus.ACTIVE;
		}));
		if (active) {
			generator.generate(scheduleId);
		}
		return get(driverId, scheduleId);
	}

	/** On every chosen weekday. */
	private void requireServiceHours(RouteVersion route, RecurringSchedulesRecord schedule) {
		for (int day : DriverRideViews.days(schedule.getDaysOfWeek())) {
			rules.requireServiceHours(route, DayOfWeek.of(day), schedule.getDepartureLocalTime());
		}
	}

	private static ApiException notFound() {
		return new ApiException(ErrorCode.NOT_FOUND);
	}

}
