package com.condoride.api.ride.application;

import java.time.Clock;
import java.time.DayOfWeek;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalTime;
import java.time.ZonedDateTime;
import java.util.ArrayList;
import java.util.Collection;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import com.condoride.api.driver.application.PublishEligibility.Eligibility;
import com.condoride.api.fleet.application.Vehicles.VehicleView;
import com.condoride.api.geo.application.RouteCatalog.RouteVersion;
import com.condoride.api.geo.application.RouteCatalog.Stop;
import com.condoride.api.payment.application.CashPayment;
import com.condoride.api.payment.application.OnlinePayment;
import com.condoride.api.platform.money.Money;
import com.condoride.api.platform.time.TimeConfig;
import com.condoride.api.platform.web.problem.ApiException;
import com.condoride.api.platform.web.problem.ErrorCode;
import com.condoride.api.platform.web.problem.FieldErrors;
import com.condoride.api.ride.application.JourneyPlan.Location;
import com.condoride.api.ride.application.RideCommands.ServiceLocation;
import com.condoride.api.ride.application.RideTypes.DepartureCommitment;
import com.condoride.api.ride.application.RideTypes.PaymentMethod;
import com.condoride.api.ride.application.RideViews.PaymentWays;

import org.springframework.stereotype.Component;

/**
 * What a driver may offer (technical design §8.1), the same for a single ride, an estimate and a generated ride. Only
 * the overlap with other rides is checked elsewhere ({@link RidePublisher}), because it needs the locks.
 */
@Component
class PublishRules {

	private final RideProperties properties;

	private final RideRules rules;

	private final Clock clock;

	private final OnlinePayment onlinePayment;

	private final CashPayment cashPayment;

	PublishRules(RideProperties properties, RideRules rules, OnlinePayment onlinePayment,
			CashPayment cashPayment, Clock clock) {
		this.cashPayment = cashPayment;
		this.onlinePayment = onlinePayment;
		this.properties = properties;
		this.rules = rules;
		this.clock = clock;
	}

	/** Departure days are calendar days in Addis Ababa. */
	static LocalDate addisDay(Instant instant) {
		return LocalDate.ofInstant(instant, TimeConfig.ADDIS_ABABA);
	}

	LocalDate today() {
		return addisDay(clock.instant());
	}

	/** @param chosen {@code null} for every location of the route, with the route's permissions */
	JourneyPlan plan(Eligibility eligibility, RouteVersion route, Instant departureAt, int seats,
			List<ServiceLocation> chosen) {
		VehicleView vehicle = requireEligible(eligibility);
		requireUsable(route);
		requireSeats(vehicle, seats);
		List<Location> locations = locations(route, chosen);
		requireDeparture(departureAt);
		ZonedDateTime local = departureAt.atZone(TimeConfig.ADDIS_ABABA);
		requireServiceHours(route, local.getDayOfWeek(), local.toLocalTime());
		return new JourneyPlan(vehicle, route, departureAt, seats, locations, chosen == null);
	}

	VehicleView requireEligible(Eligibility eligibility) {
		if (eligibility.blocker() != null) {
			throw new ApiException(ErrorCode.DRIVER_NOT_ELIGIBLE, "problem.ride.notEligible." + eligibility.blocker().name());
		}
		return eligibility.vehicle();
	}

	/** @param route {@code null} when the version does not exist */
	void requireUsable(RouteVersion route) {
		if (route == null || !route.route().active()) {
			throw new ApiException(ErrorCode.ROUTE_INCOMPATIBLE, "problem.ride.routeNotActive");
		}
		if (!route.current()) {
			throw new ApiException(ErrorCode.ROUTE_INCOMPATIBLE, "problem.ride.routeChanged");
		}
	}

	void requireSeats(VehicleView vehicle, int seats) {
		if (seats < 1) {
			throw FieldErrors.of("seatsOffered", "must be at least 1");
		}
		if (vehicle.approvedPassengerSeats() == null || seats > vehicle.approvedPassengerSeats()) {
			throw new ApiException(ErrorCode.SEATS_EXCEED_CAPACITY, "problem.ride.seats",
					vehicle.approvedPassengerSeats() == null ? 0 : vehicle.approvedPassengerSeats());
		}
	}

	/** In route order. */
	List<Location> locations(RouteVersion route, List<ServiceLocation> chosen) {
		if (chosen == null) {
			Stop first = route.stops().stream().filter(Stop::pickupAllowed).findFirst().orElseThrow();
			return route.stops()
				.stream()
				.map(stop -> new Location(stop, stop.pickupAllowed(), stop.dropoffAllowed(), stop == first))
				.toList();
		}
		Map<UUID, ServiceLocation> byPlace = new HashMap<>();
		for (ServiceLocation location : chosen) {
			if (byPlace.put(location.placeId(), location) != null) {
				throw locationProblem("duplicate");
			}
		}
		List<Location> locations = new ArrayList<>();
		for (Stop stop : route.stops()) {
			ServiceLocation choice = byPlace.remove(stop.placeId());
			if (choice == null) {
				continue;
			}
			Location location = new Location(stop, Boolean.TRUE.equals(choice.pickup()),
					Boolean.TRUE.equals(choice.dropoff()), Boolean.TRUE.equals(choice.initialCollection()));
			if (!location.pickup() && !location.dropoff()) {
				throw locationProblem("unused");
			}
			if ((location.pickup() && !stop.pickupAllowed()) || (location.dropoff() && !stop.dropoffAllowed())) {
				throw locationProblem("notAllowed");
			}
			if (location.initialCollection() && !location.pickup()) {
				throw locationProblem("collectionWithoutPickup");
			}
			locations.add(location);
		}
		if (!byPlace.isEmpty()) {
			throw locationProblem("notOnRoute");
		}
		Location collection = locations.stream()
			.filter(Location::initialCollection)
			.findFirst()
			.orElseThrow(() -> locationProblem("noCollection"));
		if (locations.stream()
			.noneMatch(location -> location.dropoff() && location.stop().seq() > collection.stop().seq())) {
			throw locationProblem("noDropoff");
		}
		return locations;
	}

	private static ApiException locationProblem(String detail) {
		return new ApiException(ErrorCode.COLLECTION_LOCATION_INVALID, "problem.ride.location." + detail);
	}

	/** In the future and within the horizon. Check it before converting the time to a local date: any instant may come in. */
	void requireDeparture(Instant departureAt) {
		Instant now = clock.instant();
		if (!departureAt.isAfter(now)) {
			throw policyProblem("departurePast");
		}
		if (departureAt.isAfter(now.plus(properties.publishHorizon()))) {
			throw policyProblem("departureTooFar", properties.publishHorizon().toDays());
		}
	}

	/** @param time wall clock in Addis Ababa */
	void requireServiceHours(RouteVersion route, DayOfWeek day, LocalTime time) {
		if (!route.windows().isEmpty() && route.windows().stream().noneMatch(window -> window.contains(day, time))) {
			throw new ApiException(ErrorCode.ROUTE_INCOMPATIBLE, "problem.ride.outsideServiceHours");
		}
	}

	/**
	 * Every ride can be paid online while the platform takes online payments, also when the driver leaves it out. Cash
	 * needs both: a driver's consent from before the platform switched cash off is not kept for later.
	 *
	 * @return whether the ride takes cash as well
	 */
	boolean takesCash(Collection<PaymentMethod> methods) {
		boolean allowed = cashPayment.on();
		boolean cash = allowed && methods != null && methods.contains(PaymentMethod.CASH);
		if (!cash && !onlinePayment.on()) {
			throw FieldErrors.of("paymentMethods", allowed ? "must contain CASH while nobody can pay online"
					: "passengers cannot pay at present, neither online nor in cash");
		}
		return cash;
	}

	PaymentWays paymentWays() {
		return new PaymentWays(onlinePayment.on(), cashPayment.on());
	}

	int bookingCutoffMinutes(Integer requested) {
		int minutes = requested == null ? rules.bookingCutoffMinutes() : requested;
		if (minutes < 0 || minutes > properties.maxBookingCutoffMinutes()) {
			throw FieldErrors.of("bookingCutoffMinutes",
					"must be between 0 and " + properties.maxBookingCutoffMinutes());
		}
		return minutes;
	}

	/** Checks the condition of a CONDITIONAL departure and fills in its deadline. */
	Policy policy(DepartureCommitment commitment, Integer minimumPassengers, Money minimumRevenue, Instant deadlineAt,
			Instant departureAt, int seats) {
		if (commitment == null || commitment == DepartureCommitment.GUARANTEED) {
			if (minimumPassengers != null || minimumRevenue != null || deadlineAt != null) {
				throw policyProblem("guaranteedWithCondition");
			}
			return Policy.GUARANTEED;
		}
		if (minimumPassengers == null && minimumRevenue == null) {
			throw policyProblem("conditionMissing");
		}
		if (minimumPassengers != null && (minimumPassengers < 1 || minimumPassengers > seats)) {
			throw policyProblem("minimumPassengers", seats);
		}
		if (minimumRevenue != null
				&& (minimumRevenue.amountMinor() <= 0 || !Money.ETB.equals(minimumRevenue.currency()))) {
			throw policyProblem("minimumRevenue");
		}
		Instant deadline = deadlineAt != null ? deadlineAt : departureAt.minus(properties.conditionalDecisionBefore());
		if (!deadline.isAfter(clock.instant()) || deadline.isAfter(departureAt)) {
			throw policyProblem("deadline");
		}
		return new Policy(DepartureCommitment.CONDITIONAL, minimumPassengers,
				minimumRevenue == null ? null : minimumRevenue.amountMinor(), deadline);
	}

	private static ApiException policyProblem(String detail, Object... args) {
		return new ApiException(ErrorCode.INVALID_DEPARTURE_POLICY, "problem.ride.departure." + detail, args);
	}

	/** Everything after the commitment is {@code null} for GUARANTEED. */
	record Policy(DepartureCommitment commitment, Integer minimumPassengers, Long minimumRevenueMinor,
			Instant deadlineAt) {

		static final Policy GUARANTEED = new Policy(DepartureCommitment.GUARANTEED, null, null, null);

	}

}
