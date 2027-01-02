package com.condoride.api.booking.application;

import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.UUID;

import com.condoride.api.EndpointAccessTests;
import com.condoride.api.IntegrationTest;
import com.condoride.api.SampleRequests;
import com.condoride.api.TestNumbers;
import com.condoride.api.booking.application.BookingApi.Passenger;
import com.condoride.api.booking.application.RepeatApi.Schedule;
import com.condoride.api.payment.application.PaymentRounds;
import com.condoride.api.platform.security.AccessTokens;
import com.condoride.api.ride.application.PublishedRides.Published;
import com.condoride.api.ride.application.RideFixtures;
import org.jooq.DSLContext;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpHeaders;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;

import static com.condoride.api.booking.application.BookingApi.outcome;
import static com.condoride.api.booking.application.BookingApi.read;
import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * Knowing the id of a record of somebody else is worth nothing (technical design §20.2). Every endpoint of the apps with
 * an id in its path is asked by everybody but the owner: a stranger, a passenger of the same ride, its driver, its
 * passenger. All of them are passengers and approved drivers, so only the owner is missing. A new endpoint fails here
 * until it has a record in {@link #setUp()} or a reason in {@link #FOR_EVERYBODY}.
 */
@IntegrationTest
class SomebodyElsesRecordsTests {

	/** Rides, routes and drivers' photos are what everybody searches; a device id only names a phone of the person who asks. */
	private static final Set<String> FOR_EVERYBODY = Set.of("/v1/rides/{rideId}", "/v1/rides/{rideId}/stops",
			"/v1/routes/{id}/locations", "/v1/routes/{id}/peak", "/v1/routes/{id}/timeline", "/v1/driver-photos/{photoId}",
			"/v1/me/devices/{deviceId}");

	private static final List<String> BOTH = List.of("PASSENGER", "DRIVER");

	@Autowired
	MockMvc mvc;

	@Autowired
	DSLContext db;

	@Autowired
	AccessTokens tokens;

	/** @param mayToo who may use it besides the owner */
	private record Target(Passenger owner, Map<String, Object> variables, Set<Passenger> mayToo) {
	}

	private final Map<String, Target> targets = new LinkedHashMap<>();

	private final Map<String, Passenger> people = new LinkedHashMap<>();

	private BookingApi api;

	private OnTheWay way;

	private Published ride;

	private Passenger hana;

	private Passenger stranger;

	private UUID booking;

	private UUID vehicle;

	private Schedule schedule;

	@BeforeEach
	void setUp() throws Exception {
		PaymentRounds.online(db, true);
		api = new BookingApi(mvc, db, tokens);
		way = new OnTheWay(api, null);
		hana = both(api.passenger().id());
		RideFixtures.Driver other = new RideFixtures(mvc, db, tokens).driver();
		stranger = both(other.id());
		vehicle = other.vehicle();
		Passenger fellow = both(api.passenger().id());
		Published asking = api.rides.publish(Instant.now().plus(Duration.ofHours(5)), 4);
		UUID asked = api.booked(hana, asking, 2, 4, 1);
		db.execute("UPDATE booking.bookings SET status = 'PENDING_DRIVER_APPROVAL', confirmed_at = NULL, "
				+ "participation_type = 'EN_ROUTE', driver_response_expires_at = now() + interval '5 minutes' WHERE id = ?", asked);
		ride = way.today(4);
		Passenger driver = OnTheWay.driver(ride);
		booking = api.booked(hana, ride, 0, 4, 1);
		api.booked(fellow, ride, 0, 4, 1);
		people.putAll(Map.of("a stranger", stranger, "a passenger of the ride", fellow, "the driver", driver, "the passenger",
				hana));

		owns(hana, "/v1/bookings/{id}", booking);
		owns(OnTheWay.driver(asking), "/v1/driver/bookings/{id}", asked);
		owns(driver, "/v1/driver/rides/{id}", ride.id());
		targets.put("/v1/rides/{id}/live", new Target(driver, Map.of("id", ride.id()), Set.of(hana, fellow)));
		targets.put("/v1/contacts/{bookingId}", new Target(hana, Map.of("bookingId", booking), Set.of(driver)));
		owns(driver, "/v1/driver/vehicles/{id}", ride.vehicleId());
		owns(driver, "/v1/payments/{id}", read(api.send(driver,
				post("/v1/driver/deposits").header("Idempotency-Key", UUID.randomUUID().toString()),
				"{\"amountMinor\":20000}").andExpect(status().isCreated()), "$.id"));
		owns(driver, "/v1/driver/documents/{id}", db.fetchValue(
				"SELECT id FROM driver.verification_documents WHERE uploaded_by = ? LIMIT 1", driver.id()));
		RepeatApi repeating = new RepeatApi(mvc, db, tokens);
		schedule = repeating.schedule(3, 4);
		owns(new Passenger(schedule.driver().id(), schedule.driver().bearer()), "/v1/driver/recurring-schedules/{id}",
				schedule.id());
		targets.put("/v1/recurring-seat-bookings/{id}", new Target(hana,
				Map.of("id", repeating.repeated(hana, schedule, RepeatApi.EVERY_DAY), "date", RepeatApi.FIRST), Set.of()));
		owns(hana, "/v1/me/saved-routes/{id}", created("/v1/me/saved-routes", """
				{"originPlaceId":"%s","destinationPlaceId":"%s","daysOfWeek":31,"windowStart":"06:30","windowEnd":"08:00"}"""
			.formatted(ride.places().get(0), ride.places().get(4)), "$.id"));
		owns(hana, "/v1/me/trusted-contacts/{id}", created("/v1/me/trusted-contacts", "{\"name\":\"Mother\",\"phone\":\"07"
				+ TestNumbers.next() + "\"}", "$.id"));
		owns(hana, "/v1/sos/{id}", created("/v1/sos", "{\"rideId\":\"%s\"}".formatted(ride.id()), "$.id"));
		owns(hana, "/v1/support-cases/{id}", created("/v1/support-cases",
				"{\"topic\":\"OTHER\",\"role\":\"PASSENGER\",\"message\":\"Hello\"}", "$.supportCase.id"));
		targets.put("/v1/rides/smart-search/{searchId}", new Target(hana, Map.of("searchId", created("/v1/rides/smart-search", """
				{"criteria":{"origin":{"placeId":"%s"},"destination":{"placeId":"%s"},"seats":1}}""".formatted(
				ride.places().get(0), ride.places().get(4)), "$.searchId")), Set.of()));
	}

	/** Calls for help and cases that stay open would show up in the tests of the desks. */
	@AfterEach
	void tearDown() {
		PaymentRounds.online(db, false);
		for (String table : List.of("incident_texts", "incident_entries")) {
			db.execute("DELETE FROM safety." + table + " WHERE incident_id IN (SELECT id FROM safety.incidents "
					+ "WHERE reporter_user_id = ?)", hana.id());
		}
		db.execute("DELETE FROM safety.incidents WHERE reporter_user_id = ?", hana.id());
		db.execute("DELETE FROM safety.support_entries WHERE case_id IN (SELECT id FROM safety.support_cases "
				+ "WHERE user_id = ?)", hana.id());
		db.execute("DELETE FROM safety.support_cases WHERE user_id = ?", hana.id());
	}

	@Test
	void nobodyButTheOwnerReachesARecord() throws Exception {
		SampleRequests samples = new SampleRequests(mvc);
		Map<String, Target> endpoints = new TreeMap<>();
		List<String> wrong = new ArrayList<>();
		for (String endpoint : EndpointAccessTests.listed().keySet()) {
			String path = endpoint.substring(endpoint.indexOf(' ') + 1);
			if (path.startsWith("/v1/") && path.contains("{") && !FOR_EVERYBODY.contains(path)) {
				targets.entrySet()
					.stream()
					.filter(target -> path.equals(target.getKey()) || path.startsWith(target.getKey() + "/"))
					.max(Comparator.comparing(target -> target.getKey().length()))
					.ifPresentOrElse(target -> endpoints.put(endpoint, target.getValue()),
							() -> wrong.add(endpoint + ": whose is it?"));
			}
		}

		String before = records();
		for (Map.Entry<String, Target> endpoint : endpoints.entrySet()) {
			Target target = endpoint.getValue();
			for (Map.Entry<String, Passenger> person : people.entrySet()) {
				if (!person.getValue().id().equals(target.owner().id()) && !target.mayToo().contains(person.getValue())) {
					String outcome = outcome(sent(samples, endpoint.getKey(), target, person.getValue()));
					// Deleting what is not there succeeds: nothing is deleted, as records() shows.
					boolean nothing = endpoint.getKey().startsWith("DELETE") && outcome.equals("204");
					if (!nothing && !outcome.equals("404 NOT_FOUND")) {
						wrong.add(endpoint.getKey() + " by " + person.getKey() + ": " + outcome);
					}
				}
			}
		}
		assertThat(wrong).isEmpty();
		assertThat(records()).as("the records after all that").isEqualTo(before);

		// The same requests are about something for the owner. What deletes comes last.
		for (Map.Entry<String, Target> endpoint : endpoints.entrySet()
			.stream()
			.sorted(Comparator.comparing(entry -> entry.getKey().startsWith("DELETE")))
			.toList()) {
			MockHttpServletResponse response = sent(samples, endpoint.getKey(), endpoint.getValue(),
					endpoint.getValue().owner()).andReturn().getResponse();
			if (Set.of(400, 401, 403, 404, 500).contains(response.getStatus())) {
				wrong.add(endpoint.getKey() + " by the owner: " + response.getStatus() + " "
						+ response.getContentAsString(StandardCharsets.UTF_8));
			}
		}
		assertThat(wrong).isEmpty();
	}

	/** Ids of somebody else in the body or the query. */
	@Test
	void nobodyActsWithSomethingOfSomebodyElse() throws Exception {
		String quote = api.quoted(api.passenger(), ride, 0, 4, 1);
		Published own = api.rides.publish(Instant.now().plusSeconds(4 * 3600), 2);
		db.execute("UPDATE ride.rides SET driver_id = ? WHERE id = ?", stranger.id(), own.id());
		way.shouldHaveLeft(own, Duration.ofMinutes(5));
		db.execute("UPDATE ride.rides SET status = 'IN_PROGRESS', started_at = now() - interval '4 minutes' WHERE id = ?",
				own.id());
		String before = records();
		Map<String, String> outcomes = new LinkedHashMap<>();

		outcomes.put("book with the price of another", outcome(ask(post("/v1/bookings"), BookingApi.booking(quote, "CASH"))));
		String route = ",\"routeVersionId\":\"" + version(ride) + "\",";
		String draft = "\"vehicleId\":\"" + ride.vehicleId() + "\"" + route;
		String departure = "\"departureAt\":\"" + Instant.now().plusSeconds(8 * 3600) + "\",\"seatsOffered\":2";
		outcomes.put("estimate with the car of another",
				outcome(ask(post("/v1/driver/earnings/estimate"), "{" + draft + departure + "}")));
		outcomes.put("estimate with their own car", outcome(ask(post("/v1/driver/earnings/estimate"),
				"{\"vehicleId\":\"" + vehicle + "\"" + route + departure + "}")));
		outcomes.put("publish with the car of another",
				outcome(ask(post("/v1/driver/rides"), "{" + draft + departure + ",\"paymentMethods\":[\"CASH\"]}")));
		outcomes.put("schedule with the car of another", outcome(ask(post("/v1/driver/recurring-schedules"),
				"{" + draft + "\"daysOfWeek\":[1],\"departureTime\":\"07:00\",\"seatsOffered\":2,\"paymentMethods\":[\"CASH\"],"
						+ "\"validFrom\":\"" + RepeatApi.FIRST + "\"}")));
		outcomes.put("a paper for the car of another", outcome(ask(post("/v1/driver/documents"),
				"{\"type\":\"VEHICLE_PHOTO\",\"contentType\":\"image/jpeg\",\"sizeBytes\":2048,\"vehicleId\":\"" + ride.vehicleId()
						+ "\"}")));
		outcomes.put("positions of the ride of another", outcome(ask(post("/v1/driver/locations"),
				"{\"rideId\":\"" + ride.id() + "\",\"points\":[{\"lat\":9.01,\"lng\":38.7,\"recordedAt\":\"" + Instant.now()
						+ "\"}]}")));
		outcomes.put("call for help on the ride of another",
				outcome(ask(post("/v1/sos"), "{\"rideId\":\"" + ride.id() + "\"}")));
		outcomes.put("see the call on the ride of another", BookingApi.body(ask(get("/v1/sos?rideId=" + ride.id()), "")));
		String question = "{\"topic\":\"LOST_ITEM\",\"role\":\"%s\",\"%s\":\"%s\",\"message\":\"Hello\"}";
		outcomes.put("ask about the booking of another",
				outcome(ask(post("/v1/support-cases"), question.formatted("PASSENGER", "bookingId", booking))));
		outcomes.put("ask about the ride of another",
				outcome(ask(post("/v1/support-cases"), question.formatted("DRIVER", "rideId", ride.id()))));
		outcomes.put("no-show of a booking of another ride", read(ask(post("/v1/driver/rides/" + own.id() + "/events"),
				"{\"events\":[" + OnTheWay.event("NO_SHOW", OnTheWay.about(booking)) + "]}"), "$.results[0].code"));

		assertThat(records()).as("the records after all that").isEqualTo(before);
		String notTheirCar = "403 DRIVER_NOT_ELIGIBLE";
		assertThat(outcomes).containsExactlyInAnyOrderEntriesOf(Map.ofEntries(
				Map.entry("book with the price of another", "404 NOT_FOUND"),
				Map.entry("estimate with the car of another", notTheirCar),
				Map.entry("estimate with their own car", "200"),
				Map.entry("publish with the car of another", notTheirCar),
				Map.entry("schedule with the car of another", notTheirCar),
				Map.entry("a paper for the car of another", "400 VALIDATION_FAILED"),
				Map.entry("positions of the ride of another", "404 NOT_FOUND"),
				Map.entry("call for help on the ride of another", "404 NOT_FOUND"),
				Map.entry("see the call on the ride of another", "{}"),
				Map.entry("ask about the booking of another", "404 NOT_FOUND"),
				Map.entry("ask about the ride of another", "404 NOT_FOUND"),
				Map.entry("no-show of a booking of another ride", "NOT_FOUND")));
	}

	// ------------------------------------------------------------------------------------------------ helpers

	private Passenger both(UUID id) {
		return new Passenger(id, "Bearer " + tokens.issueForUser(id, BOTH).value());
	}

	private void owns(Passenger owner, String path, Object id) {
		targets.put(path, new Target(owner, Map.of("id", id), Set.of()));
	}

	private String created(String path, String json, String id) throws Exception {
		ResultActions result = api.send(hana, post(path).header("Idempotency-Key", UUID.randomUUID().toString()), json);
		return read(result.andExpect(status().is2xxSuccessful()), id);
	}

	private ResultActions ask(MockHttpServletRequestBuilder request, String json) throws Exception {
		return api.send(stranger, request.header("Idempotency-Key", UUID.randomUUID().toString()), json);
	}

	private ResultActions sent(SampleRequests samples, String endpoint, Target target, Passenger person) throws Exception {
		String[] parts = endpoint.split(" ");
		return mvc.perform(samples.to(parts[0], parts[1], target.variables())
			.header(HttpHeaders.AUTHORIZATION, person.bearer()));
	}

	private Object version(Published published) {
		return db.fetchValue("SELECT route_version_id FROM ride.rides WHERE id = ?", published.id());
	}

	/** Every row that mentions one of the records or their owners. What is sent to people comes later, on its own. */
	private String records() {
		List<String> ids = new ArrayList<>(List.of(hana.id().toString(), ride.driverId().toString(), ride.id().toString(),
				schedule.driver().id().toString()));
		targets.values().forEach(target -> target.variables().values().forEach(id -> ids.add(id.toString())));
		StringBuilder rows = new StringBuilder();
		for (String table : db.resultQuery("SELECT schemaname || '.' || tablename FROM pg_tables WHERE schemaname IN "
				+ "('booking', 'contact', 'demand', 'driver', 'fleet', 'identity', 'ledger', 'passenger', 'payment', 'reward', "
				+ "'ride', 'safety', 'settlement') ORDER BY 1").fetchInto(String.class)) {
			rows.append(table).append('\n');
			db.resultQuery("SELECT t::text FROM " + table + " t WHERE t::text ~ ? ORDER BY 1", String.join("|", ids))
				.fetchInto(String.class)
				.forEach(row -> rows.append(row).append('\n'));
		}
		return rows.toString();
	}

}
