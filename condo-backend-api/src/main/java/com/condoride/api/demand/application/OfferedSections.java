package com.condoride.api.demand.application;

import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.stream.Collectors;

import com.condoride.api.booking.application.RideBookings.Confirmed;
import com.condoride.api.demand.application.DiscoveryViews.ConditionalDeparture;
import com.condoride.api.demand.application.DiscoveryViews.ResultStop;
import com.condoride.api.demand.application.DiscoveryViews.ResultVehicle;
import com.condoride.api.demand.application.SearchCommands.Tab;
import com.condoride.api.driver.application.PublishEligibility;
import com.condoride.api.driver.application.PublishEligibility.Standing;
import com.condoride.api.driver.application.PublishEligibility.Trip;
import com.condoride.api.fleet.application.Vehicles.VehicleView;
import com.condoride.api.geo.application.PlaceCatalog.StopPlace;
import com.condoride.api.geo.application.RouteCatalog;
import com.condoride.api.geo.application.RouteCatalog.Route;
import com.condoride.api.geo.application.RouteCatalog.RouteVersion;
import com.condoride.api.platform.money.Money;
import com.condoride.api.platform.time.TimeConfig;
import com.condoride.api.pricing.application.Fares;
import com.condoride.api.pricing.application.Fares.Price;
import com.condoride.api.ride.application.RideSearch.Offer;
import com.condoride.api.ride.application.RideSearch.Point;
import com.condoride.api.ride.application.RideSearch.Section;
import com.condoride.api.ride.application.RideTypes.DepartureCommitment;
import com.condoride.api.ride.application.RideTypes.PaymentMethod;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import org.springframework.stereotype.Component;

/**
 * Checks and prices sections of rides with the same few queries however many there are, and turns them into what the
 * passenger sees.
 */
@Component
class OfferedSections {

	private static final Logger log = LoggerFactory.getLogger(OfferedSections.class);

	private final PublishEligibility eligibility;

	private final RouteCatalog routes;

	private final Fares fares;

	private final DemandProperties properties;

	private final Clock clock;

	OfferedSections(PublishEligibility eligibility, RouteCatalog routes, Fares fares, DemandProperties properties,
			Clock clock) {
		this.eligibility = eligibility;
		this.routes = routes;
		this.fares = fares;
		this.properties = properties;
		this.clock = clock;
	}

	/**
	 * The sections whose driver, vehicle, documents and route are still valid on the departure day and that have a
	 * fare. Same order.
	 */
	List<Offered> valid(List<Section> sections, int seats) {
		if (sections.isEmpty()) {
			return List.of();
		}
		Map<Trip, Standing> standings = eligibility
			.checkAll(sections.stream().map(section -> trip(section.ride())).collect(Collectors.toSet()));
		Map<UUID, RouteVersion> versions = routes
			.findAll(sections.stream().map(section -> section.ride().routeVersionId()).collect(Collectors.toSet()));
		List<Section> valid = sections.stream()
			.filter(section -> standings.get(trip(section.ride())).eligibility().blocker() == null)
			.filter(section -> versions.get(section.ride().routeVersionId()).route().active())
			.toList();
		List<Optional<Price>> prices = fares.priceAvailable(valid.stream()
			.map(section -> priced(section, versions.get(section.ride().routeVersionId()).route()))
			.toList(), seats);
		List<Offered> offered = new ArrayList<>();
		for (int i = 0; i < valid.size(); i++) {
			Section section = valid.get(i);
			Standing standing = standings.get(trip(section.ride()));
			Route route = versions.get(section.ride().routeVersionId()).route();
			prices.get(i)
				.ifPresentOrElse(price -> offered.add(new Offered(section, route, standing.eligibility().vehicle(),
						standing.driverFirstName(), price)), () -> log.warn(
								"Ride {} on route {} left out: no {} fare from stop {} to stop {}", section.ride().id(),
								route.code(), section.ride().vehicleCategoryCode(), section.pickup().seq(),
								section.dropoff().seq()));
		}
		return offered;
	}

	/** The departure day counts, in Addis Ababa. */
	static Trip trip(Offer ride) {
		return new Trip(ride.driverId(), ride.vehicleId(), LocalDate.ofInstant(ride.departureAt(), TimeConfig.ADDIS_ABABA));
	}

	/** What the fare depends on: planned times and offsets of the ride's own route version. */
	static Fares.Section priced(Section section, Route route) {
		return new Fares.Section(route.id(), route.directionType(), route.originCommunityId(),
				section.ride().vehicleCategoryCode(), section.pickup().placeId(), section.dropoff().placeId(),
				section.dropoff().offsetM() - section.pickup().offsetM(),
				Math.toIntExact(section.dropoff().at().getEpochSecond() - section.pickup().at().getEpochSecond()),
				section.pickup().at());
	}

	List<Tab> tabs(Offer ride, boolean enoughSeats) {
		Instant now = clock.instant();
		List<Tab> tabs = new ArrayList<>();
		if (ride.publishedAt().isAfter(now.minus(properties.newlyPublished()))) {
			tabs.add(Tab.NEW);
		}
		tabs.add(ride.departureAt().isAfter(now.plus(properties.departingSoon())) ? Tab.SCHEDULED : Tab.DEPARTING_SOON);
		if (enoughSeats) {
			tabs.add(Tab.AVAILABLE_SEATS);
		}
		return List.copyOf(tabs);
	}

	static List<PaymentMethod> paymentMethods(Offer ride) {
		List<PaymentMethod> methods = new ArrayList<>();
		if (ride.cashAllowed()) {
			methods.add(PaymentMethod.CASH);
		}
		if (ride.digitalAllowed()) {
			methods.add(PaymentMethod.GATEWAY);
		}
		return List.copyOf(methods);
	}

	/** @param confirmed {@code null} without bookings; the result is {@code null} for a guaranteed departure */
	static ConditionalDeparture conditional(Offer ride, Confirmed confirmed) {
		if (ride.departureCommitment() != DepartureCommitment.CONDITIONAL) {
			return null;
		}
		return new ConditionalDeparture(ride.minimumPassengers(), ride.minimumJourneyRevenue(),
				ride.decisionDeadlineAt(), confirmed == null ? 0 : confirmed.passengers(),
				Money.etb(confirmed == null ? 0 : confirmed.revenueMinor()));
	}

	/** @param walkMeters {@code null} when nobody asked from where */
	static ResultStop stop(Point point, StopPlace place, Integer walkMeters) {
		return new ResultStop(point.seq(), point.placeId(), place.nameEn(), place.nameAm(), place.location(), walkMeters,
				point.at());
	}

	static ResultVehicle vehicle(VehicleView vehicle) {
		return new ResultVehicle(vehicle.categoryCode(), vehicle.make(), vehicle.model(), vehicle.colourEn(),
				vehicle.colourAm(), maskedPlate(vehicle));
	}

	/** Always four dots, so the length says nothing either. */
	static String maskedPlate(VehicleView vehicle) {
		String number = vehicle.plateNumber();
		return vehicle.plateCode() + "-" + vehicle.plateRegion() + "••••" + number.charAt(number.length() - 1);
	}

	record Offered(Section section, Route route, VehicleView vehicle, String driverFirstName, Price price) {

		UUID rideId() {
			return section.ride().id();
		}

	}

}
