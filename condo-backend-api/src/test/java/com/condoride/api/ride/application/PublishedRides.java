package com.condoride.api.ride.application;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

import com.condoride.api.platform.security.AccessTokens;
import com.jayway.jsonpath.JsonPath;
import org.jooq.DSLContext;

import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** Published rides for the tests of other modules, made through the API with {@link RideFixtures}. */
public final class PublishedRides {

	private final RideFixtures fixtures;

	public PublishedRides(MockMvc mvc, DSLContext db, AccessTokens tokens) {
		this.fixtures = new RideFixtures(mvc, db, tokens);
	}

	/** @param places the 5 stops in order, 10 minutes apart: the first only for pickup, the last only for drop-off */
	public record Published(UUID id, UUID driverId, String driverBearer, UUID vehicleId, UUID routeId,
			List<UUID> places, Instant departureAt) {
	}

	/** By a new driver on a new route; cash, booking closes 10 minutes before departure. */
	public Published publish(Instant departureAt, int seats) throws Exception {
		return publish(fixtures.driver(), departureAt, seats);
	}

	/** Another ride of the same driver, on a new route. */
	public Published another(Published ride, Instant departureAt, int seats) throws Exception {
		return publish(driver(ride), departureAt, seats);
	}

	private Published publish(RideFixtures.Driver driver, Instant departureAt, int seats) throws Exception {
		RideFixtures.Route route = fixtures.route();
		String ride = JsonPath.read(RideFixtures.body(
				fixtures.as(driver, post("/v1/driver/rides"), RideFixtures.ride(driver, route, departureAt, seats))
					.andExpect(status().isCreated())),
				"$.id");
		return new Published(UUID.fromString(ride), driver.id(), driver.bearer(), driver.vehicle(), route.id(),
				route.places(), departureAt);
	}

	/** Cancelled by its driver. */
	public ResultActions cancel(Published ride) throws Exception {
		return fixtures.as(driver(ride), post("/v1/driver/rides/" + ride.id() + "/cancel"),
				"{\"reason\":\"The car broke down\"}");
	}

	public ResultActions asDriver(Published ride) throws Exception {
		return fixtures.as(driver(ride), get("/v1/driver/rides/" + ride.id()), "");
	}

	private static RideFixtures.Driver driver(Published ride) {
		return new RideFixtures.Driver(ride.driverId(), ride.vehicleId(), ride.driverBearer());
	}

	/** 07:00 in Addis Ababa, this many days from now. */
	public static Instant morning(int daysAhead) {
		return RideFixtures.morning(daysAhead);
	}

}
