package com.condoride.api.reward.application;

import java.time.LocalDate;
import java.time.ZonedDateTime;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;

import com.condoride.api.booking.application.PaidTrips;
import com.condoride.api.booking.application.PaidTrips.PaidTrip;
import com.condoride.api.geo.application.PeakHours;
import com.condoride.api.geo.application.RouteCatalog;
import com.condoride.api.platform.events.ProcessedEvents;
import com.condoride.api.platform.time.TimeConfig;
import com.condoride.api.reward.application.RewardEvents.ProgrammeResumed;
import com.condoride.api.reward.application.RewardTypes.Audience;
import com.condoride.api.reward.application.RewardTypes.ProgrammeKind;
import com.condoride.api.reward.application.RewardTypes.ProgrammeStatus;
import com.condoride.api.reward.application.Terms.CompletedRun;
import com.condoride.api.reward.infrastructure.ProgrammeStore;
import com.condoride.api.ride.application.CompletedRides;
import com.condoride.api.ride.application.CompletedRides.Run;
import com.condoride.api.ride.application.RideEvents.RideCompleted;
import com.condoride.api.ride.application.Rides;
import com.condoride.api.ride.application.Rides.Ride;
import com.condoride.jooq.reward.tables.records.ProgrammesRecord;

import org.springframework.modulith.events.ApplicationModuleListener;
import org.springframework.stereotype.Component;

/** Gives rewards after a ride: each once, however often its completion is delivered (technical design §14). */
@Component
class RewardListener {

	private final ProgrammeStore programmes;

	private final DriverAwards driverAwards;

	private final RideCredits rideCredits;

	private final Referrals referrals;

	private final Rides rides;

	private final CompletedRides completed;

	private final PaidTrips trips;

	private final RouteCatalog routes;

	private final PeakHours peakHours;

	private final ProcessedEvents processed;

	RewardListener(ProgrammeStore programmes, DriverAwards driverAwards, RideCredits rideCredits, Referrals referrals,
			Rides rides, CompletedRides completed, PaidTrips trips, RouteCatalog routes, PeakHours peakHours,
			ProcessedEvents processed) {
		this.programmes = programmes;
		this.driverAwards = driverAwards;
		this.rideCredits = rideCredits;
		this.referrals = referrals;
		this.rides = rides;
		this.completed = completed;
		this.trips = trips;
		this.routes = routes;
		this.peakHours = peakHours;
		this.processed = processed;
	}

	@ApplicationModuleListener
	void on(RideCompleted event) {
		if (!processed.markProcessed("reward.ride-completed", event.eventId())) {
			return;
		}
		List<PaidTrip> paid = trips.on(event.rideId());
		if (paid.isEmpty()) {
			return;
		}
		Set<UUID> passengers = paid.stream().map(PaidTrip::passengerId).collect(Collectors.toSet());
		List<ProgrammesRecord> locked = programmes.lockRunning(passengers);
		if (locked.isEmpty()) {
			return;
		}
		CompletedRun ride = run(event.rideId(), paid);
		driverAwards.count(ride, locked);
		rideCredits.cashback(ride, paid, locked);
		referrals.ridden(passengers, locked);
	}

	private CompletedRun run(UUID rideId, List<PaidTrip> paid) {
		Ride ride = rides.find(rideId).orElseThrow();
		Run run = completed.run(rideId).orElseThrow();
		UUID routeId = routes.find(ride.routeVersionId()).orElseThrow().route().id();
		ZonedDateTime departure = ride.departureAt().atZone(TimeConfig.ADDIS_ABABA);
		boolean peak = peakHours.of(Set.of(routeId))
			.get(routeId)
			.stream()
			.anyMatch(window -> window.contains(departure.getDayOfWeek(), departure.toLocalTime()));
		return new CompletedRun(rideId, ride.driverId(), run.completedAt(),
				LocalDate.ofInstant(run.completedAt(), TimeConfig.ADDIS_ABABA), run.onTime(), peak, routeId,
				ride.vehicleCategoryCode(), paid.stream().mapToInt(PaidTrip::seats).sum());
	}

	@ApplicationModuleListener
	void on(ProgrammeResumed event) {
		ProgrammesRecord programme = programmes.lock(event.programmeId()).orElseThrow();
		if (!Terms.is(programme, ProgrammeStatus.ACTIVE)) {
			return;
		}
		if (Terms.kind(programme).audience() == Audience.DRIVERS) {
			driverAwards.settleWaiting(programme);
		}
		else if (Terms.kind(programme) == ProgrammeKind.REFERRAL) {
			referrals.settleWaiting(programme);
		}
	}

}
