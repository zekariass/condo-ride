package com.condoride.api.ride.application;

import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalTime;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.Callable;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;

import com.condoride.api.StaffTokens;
import com.condoride.api.TestNumbers;
import com.condoride.api.platform.security.AccessTokens;
import com.condoride.api.platform.time.TimeConfig;
import org.jooq.DSLContext;

import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;

/**
 * Approved drivers, vehicles and active routes for the ride tests, written straight to the database: the screens that
 * create them have their own tests. Everything is new per call, so tests do not meet each other's rides.
 */
public final class RideFixtures {

	/** Seconds from the first stop of {@link #route()} to the last one: 5 stops, 10 minutes and 3 km apart. */
	public static final int DURATION_S = 2400;

	private static final LocalDate FAR = LocalDate.of(2099, 1, 1);

	final MockMvc mvc;

	final DSLContext db;

	final AccessTokens tokens;

	private final UUID staffId;

	public RideFixtures(MockMvc mvc, DSLContext db, AccessTokens tokens) {
		this.mvc = mvc;
		this.db = db;
		this.tokens = tokens;
		this.staffId = new StaffTokens(db, tokens).staff("VERIFICATION_OFFICER").id();
		prices();
	}

	/**
	 * Open-ended prices of the real categories and the global commission, once for the shared database. The tests must not
	 * depend on the numbers; the pricing tests use categories of their own.
	 */
	private void prices() {
		for (String category : List.of("CAR", "MINIVAN")) {
			db.execute("INSERT INTO pricing.distance_fare_rules (id, vehicle_category_code, base_minor, per_km_minor, "
					+ "per_min_minor, min_fare_minor, max_fare_minor, version, status, effective_from, approved_at) "
					+ "VALUES (?, ?, 1000, 100, 0, 1000, 100000, 1, 'ACTIVE', '2020-01-01', now()) ON CONFLICT DO NOTHING",
					UUID.randomUUID(), category);
		}
		db.execute("INSERT INTO pricing.commission_rules (id, scope_type, rate_bps, version, status, effective_from, approved_at) "
				+ "VALUES (?, 'GLOBAL', 1000, 1, 'ACTIVE', '2020-01-01', now()) ON CONFLICT DO NOTHING", UUID.randomUUID());
	}

	/** @param vehicle an approved car with 4 seats, registered by the driver */
	public record Driver(UUID id, UUID vehicle, String bearer) {
	}

	/** @param places in route order */
	public record Route(UUID id, UUID versionId, List<UUID> places) {
	}

	public Driver driver() {
		UUID id = UUID.randomUUID();
		db.execute("INSERT INTO identity.users (id, phone_e164, first_name, last_name) VALUES (?, ?, 'Abel', 'Tesfaye')", id,
				"+2519" + TestNumbers.next());
		db.execute("INSERT INTO driver.driver_profiles (user_id, operator_type, verification_status, first_name, last_name, "
				+ "licence_grade, submitted_at, approved_at) VALUES (?, 'LICENSED_RIDE_HAILING_CAR', 'APPROVED', 'Abel', "
				+ "'Tesfaye', '3', now(), now())", id);
		for (String type : List.of("PHOTO", "NATIONAL_ID", "DRIVING_LICENCE", "OPERATING_LICENCE")) {
			document(id, "DRIVER", id, type);
		}
		db.execute("INSERT INTO driver.driver_photos (driver_id, document_id, photo_id, image, made_at) SELECT ?, id, "
				+ "gen_random_uuid(), '\\xffd8ff'::bytea, now() FROM driver.verification_documents "
				+ "WHERE uploaded_by = ? AND document_type = 'PHOTO'", id, id);
		UUID vehicle = vehicle(id, "CAR", 4);
		return new Driver(id, vehicle,
				"Bearer " + tokens.issueForUser(id, List.of("PASSENGER", "DRIVER")).value());
	}

	/** What passengers get to show the driver's photo. */
	public static String photoOf(DSLContext db, UUID driverId) {
		return db.fetchValue("SELECT photo_id FROM driver.driver_photos WHERE driver_id = ?", driverId).toString();
	}

	public UUID vehicle(UUID driverId, String category, int seats) {
		UUID id = UUID.randomUUID();
		db.execute("INSERT INTO fleet.vehicles (id, category_code, plate_code, plate_region, plate_number, make, model, "
				+ "colour_en, model_year, approved_passenger_seats, status, registered_by, created_at, details_changed_at) "
				+ "VALUES (?, ?, '3', 'AA', ?, 'Toyota', 'Corolla', 'White', 2018, ?, 'APPROVED', ?, now() - interval '2 days', "
				+ "now() - interval '2 days')", id, category, id.toString().substring(0, 8).toUpperCase(), seats, driverId);
		link(driverId, id, "OWNER");
		for (String type : List.of("LIBRE", "BOLO_INSPECTION", "THIRD_PARTY_INSURANCE", "VEHICLE_PHOTO")) {
			document(driverId, "VEHICLE", id, type);
		}
		return id;
	}

	/** Lets a second driver use the vehicle, with the owner's authorisation. */
	public void share(UUID vehicleId, UUID driverId) {
		link(driverId, vehicleId, "AUTHORISED_DRIVER");
		document(driverId, "VEHICLE", vehicleId, "OWNER_AUTHORISATION");
	}

	private void link(UUID driverId, UUID vehicleId, String relation) {
		db.execute("INSERT INTO fleet.driver_vehicle_authorisations (driver_id, vehicle_id, relation, valid_from) "
				+ "VALUES (?, ?, ?, '2020-01-01')", driverId, vehicleId, relation);
	}

	private void document(UUID uploadedBy, String ownerType, UUID ownerId, String type) {
		UUID id = UUID.randomUUID();
		db.execute("INSERT INTO driver.verification_documents (id, owner_type, owner_id, uploaded_by, document_type, "
				+ "storage_key, content_type, size_bytes, expires_on, status, submitted_at, reviewed_by, reviewed_at) "
				+ "VALUES (?, ?, ?, ?, ?, ?, 'image/jpeg', 2048, ?::date, 'APPROVED', now(), ?, now())", id, ownerType,
				ownerId, uploadedBy, type, "documents/" + id, FAR.toString(), staffId);
	}

	public void setExpiry(UUID uploadedBy, String type, LocalDate lastDay) {
		db.execute("UPDATE driver.verification_documents SET expires_on = ?::date WHERE uploaded_by = ? AND document_type = ?",
				lastDay.toString(), uploadedBy, type);
	}

	/** An ACTIVE route with 5 stops: the first only for pickup, the last only for drop-off, the others for both. */
	public Route route() {
		UUID id = UUID.randomUUID();
		String code = "RT-" + id.toString().substring(0, 8).toUpperCase();
		db.execute("INSERT INTO geo.routes (id, code, name_en, name_am, direction_type, status) "
				+ "VALUES (?, ?, ?, 'መስመር', 'OUTBOUND', 'ACTIVE')", id, code, "Route " + code);
		List<UUID> places = new ArrayList<>();
		for (int i = 0; i < 5; i++) {
			places.add(place(i));
		}
		return new Route(id, version(id, 1, places), places);
	}

	public UUID place(int index) {
		UUID id = UUID.randomUUID();
		db.execute("INSERT INTO geo.places (id, place_type, name_en, name_am, location, pickup_allowed, dropoff_allowed, "
				+ "stop_compliance_checked_at) VALUES (?, 'STOP', ?, ?, ST_MakePoint(38.7 + ?::int * 0.02, 9.01)::geography, "
				+ "true, true, now())", id, "Stop " + index, "ፌርማታ " + index, index);
		return id;
	}

	/** Effective since yesterday, or since {@code number} minutes later for later versions. */
	public UUID version(UUID routeId, int number, List<UUID> places) {
		UUID id = UUID.randomUUID();
		int last = places.size() - 1;
		db.execute("INSERT INTO geo.route_versions (id, route_id, version, geometry, distance_m, typical_duration_s, "
				+ "routing_source, effective_from) VALUES (?, ?, ?, ST_GeomFromText('LINESTRING(38.7 9.01, 38.78 9.01)', 4326), "
				+ "?, ?, 'STRAIGHT_LINE', now() - interval '1 day' + ? * interval '1 minute')", id, routeId, number,
				last * 3000, last * 600, number);
		for (int i = 0; i <= last; i++) {
			db.execute("INSERT INTO geo.route_locations (route_version_id, seq, place_id, offset_m, typical_offset_s, "
					+ "pickup_allowed, dropoff_allowed) VALUES (?, ?::smallint, ?, ?, ?, ?, ?)", id, i, places.get(i), i * 3000,
					i * 600, i < last, i > 0);
		}
		return id;
	}

	public void serviceWindow(Route route, int weekday, String start, String end) {
		db.execute("INSERT INTO geo.route_service_windows (route_id, weekday, starts_at, ends_at) "
				+ "VALUES (?, ?::smallint, ?::time, ?::time)", route.id(), weekday, start, end);
	}

	// ------------------------------------------------------------------------------------------------ time

	public static LocalDate today() {
		return LocalDate.now(TimeConfig.ADDIS_ABABA);
	}

	public static Instant addis(LocalDate day, String time) {
		return day.atTime(LocalTime.parse(time)).atZone(TimeConfig.ADDIS_ABABA).toInstant();
	}

	/** 07:00 in Addis Ababa, this many days from now. */
	public static Instant morning(int daysAhead) {
		return addis(today().plusDays(daysAhead), "07:00");
	}

	// ------------------------------------------------------------------------------------------------ requests

	public static String draft(Driver driver, Route route, Instant departureAt, int seats) {
		return """
				{"vehicleId":"%s","routeVersionId":"%s","departureAt":"%s","seatsOffered":%d}""".formatted(
				driver.vehicle(), route.versionId(), departureAt, seats);
	}

	public static String ride(Driver driver, Route route, Instant departureAt, int seats) {
		return with(draft(driver, route, departureAt, seats), "\"paymentMethods\":[\"CASH\"]");
	}

	public static String with(String json, String member) {
		return json.substring(0, json.length() - 1) + "," + member + "}";
	}

	public static String locations(String... locations) {
		return "\"serviceLocations\":[" + String.join(",", locations) + "]";
	}

	public static String location(UUID placeId, boolean pickup, boolean dropoff, boolean initial) {
		return "{\"placeId\":\"%s\",\"pickup\":%s,\"dropoff\":%s,\"initialCollection\":%s}".formatted(placeId, pickup,
				dropoff, initial);
	}

	public ResultActions as(Driver driver, MockHttpServletRequestBuilder request, String json) throws Exception {
		request.header(HttpHeaders.AUTHORIZATION, driver.bearer()).header("Idempotency-Key", UUID.randomUUID().toString());
		if (!json.isEmpty()) {
			request.contentType(MediaType.APPLICATION_JSON).content(json);
		}
		return mvc.perform(request);
	}

	public static String body(ResultActions result) throws Exception {
		return result.andReturn().getResponse().getContentAsString(java.nio.charset.StandardCharsets.UTF_8);
	}

	/** Runs the tasks at the same moment, each on its own thread, and returns their results in order. */
	public static <T> List<T> together(List<Callable<T>> tasks) throws Exception {
		CountDownLatch start = new CountDownLatch(1);
		try (var threads = Executors.newFixedThreadPool(tasks.size())) {
			List<Future<T>> running = new ArrayList<>();
			for (Callable<T> task : tasks) {
				running.add(threads.submit(() -> {
					start.await();
					return task.call();
				}));
			}
			start.countDown();
			List<T> results = new ArrayList<>();
			for (Future<T> future : running) {
				results.add(future.get());
			}
			return results;
		}
	}


	/** A copied ride needs its stops and segments too: the tests share a database, and other code relies on them. */
	public static void copyPath(DSLContext db, UUID from, UUID to) {
		for (String table : List.of("ride_stops", "ride_segments")) {
			db.execute("INSERT INTO ride." + table + " SELECT (jsonb_populate_record(t, jsonb_build_object('ride_id', "
					+ "?::text))).* FROM ride." + table + " t WHERE ride_id = ?", to.toString(), from);
		}
	}

}
