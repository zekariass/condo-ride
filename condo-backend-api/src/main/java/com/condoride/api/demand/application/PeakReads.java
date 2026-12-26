package com.condoride.api.demand.application;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZonedDateTime;
import java.util.Comparator;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;

import com.condoride.api.demand.application.DemandViews.DemandPrompt;
import com.condoride.api.demand.application.DemandViews.EarningsEstimate;
import com.condoride.api.demand.application.DemandViews.PeakWindow;
import com.condoride.api.demand.application.DemandViews.RoutePeak;
import com.condoride.api.demand.application.DiscoveryViews.ResultRoute;
import com.condoride.api.demand.application.PeakDemand.Peak;
import com.condoride.api.driver.application.PublishEligibility;
import com.condoride.api.fleet.application.Vehicles;
import com.condoride.api.fleet.application.Vehicles.VehicleView;
import com.condoride.api.geo.application.RouteCatalog;
import com.condoride.api.geo.application.RouteCatalog.RouteVersion;
import com.condoride.api.geo.application.RouteCatalog.Stop;
import com.condoride.api.platform.time.TimeConfig;
import com.condoride.api.platform.web.problem.ApiException;
import com.condoride.api.platform.web.problem.ErrorCode;
import com.condoride.api.pricing.application.Fares;
import com.condoride.api.ride.application.RideSupply;
import com.condoride.api.ride.application.RideSupply.Span;

import org.springframework.stereotype.Service;

/** Peak hours in the app (product requirements §10.8). Nobody learns who is waiting, only how many. */
@Service
public class PeakReads {

	private static final int MOST_PROMPTS = 3;

	/** Routes that a driver knows go first. */
	private static final Duration KNOWN_FOR = Duration.ofDays(60);

	private static final Duration STEP = Duration.ofMinutes(5);

	private final PeakBoard board;

	private final RouteCatalog routes;

	private final Vehicles vehicles;

	private final PublishEligibility eligibility;

	private final RideSupply supply;

	private final Fares fares;

	private final DemandProperties properties;

	private final Clock clock;

	PeakReads(PeakBoard board, RouteCatalog routes, Vehicles vehicles, PublishEligibility eligibility, RideSupply supply,
			Fares fares, DemandProperties properties, Clock clock) {
		this.board = board;
		this.routes = routes;
		this.vehicles = vehicles;
		this.eligibility = eligibility;
		this.supply = supply;
		this.fares = fares;
		this.properties = properties;
		this.clock = clock;
	}

	/** {@code NOT_FOUND} for a route that is not ACTIVE. */
	public RoutePeak next(UUID passengerId, UUID routeId) {
		if (routes.versionsOfActive(routeId).isEmpty()) {
			throw new ApiException(ErrorCode.NOT_FOUND);
		}
		Instant now = clock.instant();
		return new RoutePeak(board.peaks()
			.stream()
			.filter(peak -> peak.route().route().id().equals(routeId) && peak.to().isAfter(now))
			.min(Comparator.comparing(Peak::from))
			.map(peak -> peak.without(passengerId))
			.map(peak -> new PeakWindow(peak.from(), peak.to(),
					peak.waiting().size() < properties.fewestShown() ? null : peak.waiting().size()))
			.orElse(null));
	}

	/**
	 * Where another trip of this driver would help: windows short of seats at which the driver is not on the road yet.
	 * Empty for a driver who cannot publish.
	 */
	public List<DemandPrompt> prompts(UUID driverId) {
		Instant now = clock.instant();
		Instant earliest = roundedUp(now.plus(properties.promptLead()));
		List<Peak> lacking = board.peaks()
			.stream()
			.filter(peak -> !peak.to().isBefore(earliest))
			.map(peak -> peak.without(driverId))
			.filter(peak -> peak.seatsShort() > 0 && peak.waiting().size() >= properties.fewestShown())
			.toList();
		if (lacking.isEmpty()) {
			return List.of();
		}
		List<VehicleView> approved = vehicles.ofDriver(driverId)
			.stream()
			.filter(vehicle -> vehicle.status() == Vehicles.Status.APPROVED && vehicle.approvedPassengerSeats() != null)
			.sorted(Comparator.comparing(VehicleView::approvedPassengerSeats).reversed())
			.toList();
		if (approved.isEmpty()) {
			return List.of();
		}
		List<Span> busy = supply.of(driverId, now, lacking.stream().map(Peak::to).max(Instant::compareTo).orElseThrow());
		Set<UUID> driven = supply.versionsDriven(driverId, now.minus(KNOWN_FOR));
		Set<UUID> known = lacking.stream()
			.map(peak -> peak.route().route().id())
			.distinct()
			.filter(routeId -> routes.versions(routeId).stream().anyMatch(driven::contains))
			.collect(Collectors.toSet());
		return lacking.stream()
			.filter(peak -> busy.stream().noneMatch(span -> span.overlaps(peak.from(), peak.to())))
			.sorted(Comparator.comparing((Peak peak) -> !known.contains(peak.route().route().id()))
				.thenComparing(Comparator.comparingInt(Peak::seatsShort).reversed())
				.thenComparing(Peak::from)
				.thenComparing(peak -> peak.route().route().code()))
			.flatMap(peak -> prompt(driverId, peak, earliest, approved).stream())
			.limit(MOST_PROMPTS)
			.toList();
	}

	private Optional<DemandPrompt> prompt(UUID driverId, Peak peak, Instant earliest, List<VehicleView> approved) {
		Instant departure = peak.from().isBefore(earliest) ? earliest : peak.from();
		if (!inService(peak.route(), departure)) {
			return Optional.empty();
		}
		LocalDate day = peak.day();
		return approved.stream()
			.filter(vehicle -> eligibility.check(driverId, vehicle.id(), day).blocker() == null)
			.findFirst()
			.map(vehicle -> new DemandPrompt(ResultRoute.of(peak.route().route()), peak.from(), peak.to(),
					peak.waiting().size(), peak.seatsShort(), departure, estimate(peak, departure, vehicle)));
	}

	private EarningsEstimate estimate(Peak peak, Instant departure, VehicleView vehicle) {
		RouteVersion route = peak.route();
		Stop first = route.stops().getFirst();
		Stop last = route.stops().getLast();
		int riders = Math.min(peak.seatsShort(), vehicle.approvedPassengerSeats());
		return fares
			.priceAvailable(List.of(new Fares.Section(route.route().id(), route.route().directionType(),
					route.route().originCommunityId(), vehicle.categoryCode(), first.placeId(), last.placeId(),
					last.offsetM(), last.typicalOffsetS(), departure)), riders)
			.getFirst()
			.map(price -> new EarningsEstimate(riders, price.total().minus(price.commission())))
			.orElse(null);
	}

	private static boolean inService(RouteVersion route, Instant departure) {
		ZonedDateTime local = departure.atZone(TimeConfig.ADDIS_ABABA);
		return route.windows().isEmpty() || route.windows()
			.stream()
			.anyMatch(window -> window.contains(local.getDayOfWeek(), local.toLocalTime()));
	}

	private static Instant roundedUp(Instant at) {
		long step = STEP.toSeconds();
		return Instant.ofEpochSecond(Math.ceilDiv(at.getEpochSecond() + 1, step) * step);
	}

}
