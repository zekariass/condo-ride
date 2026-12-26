package com.condoride.api.reward.application;

import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.time.LocalDate;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.ThreadLocalRandom;

import com.condoride.api.StaffTokens;
import com.condoride.api.StaffTokens.Staff;
import com.condoride.api.platform.security.AccessTokens;
import com.condoride.api.platform.time.TimeConfig;
import com.condoride.api.ride.application.PublishedRides;
import com.condoride.api.ride.application.PublishedRides.Published;
import com.condoride.api.ride.application.RideEvents.RideCompleted;
import com.condoride.api.ride.application.RideFixtures;
import com.jayway.jsonpath.JsonPath;
import org.jooq.DSLContext;

import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpMethod;
import org.springframework.http.MediaType;
import org.springframework.test.util.AopTestUtils;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.transaction.support.TransactionTemplate;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.request;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * Programmes made and started through the API, and completed rides that are copies of one that was booked through it.
 * What a ride leads to is asked for at once, instead of waiting for the event.
 */
final class RewardFixtures {

	/** The fare of one seat on every ride here. */
	static final long FARE = 10_000;

	final DSLContext db;

	final RideFixtures rides;

	private final MockMvc mvc;

	private final AccessTokens tokens;

	private final TransactionTemplate tx;

	private final RewardListener listener;

	private final Staff officer;

	private final Staff approver;

	private final Published template;

	private final UUID booking;

	RewardFixtures(MockMvc mvc, DSLContext db, AccessTokens tokens, TransactionTemplate tx, RewardListener listener)
			throws Exception {
		this.mvc = mvc;
		this.db = db;
		this.tokens = tokens;
		this.tx = tx;
		this.listener = AopTestUtils.getUltimateTargetObject(listener);
		this.rides = new RideFixtures(mvc, db, tokens);
		this.officer = staff("FINANCE_OFFICER");
		this.approver = staff("FINANCE_APPROVER");
		this.template = new PublishedRides(mvc, db, tokens).publish(PublishedRides.morning(3), 4);
		Person first = passenger();
		String quote = read(call(first.bearer(), "POST", "/v1/fare-quotes",
				"{\"rideId\":\"%s\",\"pickupPlaceId\":\"%s\",\"dropoffPlaceId\":\"%s\",\"seats\":1}".formatted(template.id(),
						template.places().getFirst(), template.places().getLast()))
			.andExpect(status().isCreated()), "$.quoteId");
		this.booking = UUID.fromString(read(call(first.bearer(), "POST", "/v1/bookings",
				"{\"fareQuoteId\":\"%s\",\"paymentMethod\":\"CASH\",\"source\":\"BROWSE\"}".formatted(quote))
			.andExpect(status().isCreated()), "$.id"));
	}

	// ------------------------------------------------------------------------------------------------ people

	record Person(UUID id, String bearer) {
	}

	Person passenger() {
		UUID id = UUID.randomUUID();
		db.execute("INSERT INTO identity.users (id, phone_e164, first_name, last_name) VALUES (?, ?, 'Hana', 'Bekele')", id,
				"+2519" + ThreadLocalRandom.current().nextInt(10_000_000, 99_999_999));
		return new Person(id, "Bearer " + tokens.issueForUser(id, List.of("PASSENGER")).value());
	}

	Person driver() {
		RideFixtures.Driver driver = rides.driver();
		return new Person(driver.id(), driver.bearer());
	}

	Staff staff(String... roles) {
		return new StaffTokens(db, tokens).staff(roles);
	}

	Staff officer() {
		return officer;
	}

	Staff approver() {
		return approver;
	}

	UUID routeId() {
		return template.routeId();
	}

	// ------------------------------------------------------------------------------------------------ rides

	/** @param paid otherwise the cash was not collected */
	record Rider(UUID id, int seats, boolean paid) {

		Rider(Person person) {
			this(person.id(), 1, true);
		}

	}

	/** Completed now, on time, with these people. Nothing has been given for it yet. */
	UUID ride(UUID driverId, Rider... riders) {
		return ride(driverId, Instant.now().truncatedTo(ChronoUnit.MICROS), 0, riders);
	}

	/** @param late minutes between the planned departure and the start */
	UUID ride(UUID driverId, Instant completedAt, int late, Rider... riders) {
		UUID id = UUID.randomUUID();
		Instant started = completedAt.minus(40, ChronoUnit.MINUTES);
		String planned = started.minus(late, ChronoUnit.MINUTES).toString();
		db.execute("INSERT INTO ride.rides SELECT (jsonb_populate_record(r, jsonb_build_object('id', ?::text, 'driver_id', "
				+ "?::text, 'status', 'COMPLETED', 'booking_cutoff_at', ?::text, 'departure_at', ?::text, 'started_at', ?::text, "
				+ "'completed_at', ?::text))).* "
				+ "FROM ride.rides r WHERE id = ?", id.toString(), driverId.toString(), planned, planned, started.toString(), completedAt.toString(),
				template.id());
		db.execute("INSERT INTO ride.ride_stops SELECT (jsonb_populate_record(s, jsonb_build_object('ride_id', ?::text))).* "
				+ "FROM ride.ride_stops s WHERE ride_id = ?", id.toString(), template.id());
		for (Rider rider : riders) {
			String copy = UUID.randomUUID().toString();
			db.execute("INSERT INTO pricing.fare_quotes SELECT (jsonb_populate_record(q, jsonb_build_object('id', ?::text))).* "
					+ "FROM pricing.fare_quotes q JOIN booking.bookings b ON b.fare_quote_id = q.id WHERE b.id = ?", copy, booking);
			db.execute("INSERT INTO booking.bookings SELECT (jsonb_populate_record(b, jsonb_build_object('id', ?::text, "
					+ "'ride_id', ?::text, 'booker_user_id', ?::text, 'fare_quote_id', ?::text, 'code', 'X-' || left(?::text, 8), "
					+ "'seats', ?::int, 'fare_per_seat_minor', ?::int, 'fare_total_minor', ?::int, "
					+ "'passenger_payable_minor', ?::int, 'status', 'COMPLETED', 'cash_collection_status', ?::text, "
					+ "'boarding_method', 'PIN', 'boarded_at', now(), 'dropped_off_at', now()))).* FROM booking.bookings b WHERE id = ?", copy,
					id.toString(), rider.id().toString(), copy, copy, rider.seats(), FARE, FARE * rider.seats(),
					FARE * rider.seats(), rider.paid() ? "COLLECTED" : "NOT_COLLECTED", booking);
		}
		return id;
	}

	/** {@link #ride} with its rewards. @return the ride */
	UUID completed(UUID driverId, Rider... riders) {
		UUID ride = ride(driverId, riders);
		deliver(new RideCompleted(UUID.randomUUID(), ride, driverId, Instant.now()));
		return ride;
	}

	/** With one new passenger each. */
	void completed(UUID driverId, int times) {
		for (int i = 0; i < times; i++) {
			completed(driverId, new Rider(passenger()));
		}
	}

	void deliver(RideCompleted event) {
		tx.executeWithoutResult(status -> listener.on(event));
	}

	// ------------------------------------------------------------------------------------------------ programmes

	static LocalDate today() {
		return LocalDate.now(TimeConfig.ADDIS_ABABA);
	}

	static String money(long santim) {
		return "{\"amountMinor\":%d,\"currency\":\"ETB\"}".formatted(santim);
	}

	/** @param terms further members, for example {@code "threshold":3} */
	static String input(String kind, long budget, String... terms) {
		return """
				{"kind":"%s","nameEn":"Weekly commuter","nameAm":"የሳምንቱ","startsOn":"%s","budget":%s%s}"""
			.formatted(kind, today(), money(budget), "," + String.join(",", with(terms, "\"peakOnly\":false")));
	}

	static String cash(long amount, int rides, long budget, String... more) {
		return input("CASH_REWARD", budget, with(more, "\"metric\":\"COMPLETED_RIDES\"", "\"threshold\":" + rides,
				"\"period\":\"WHOLE\"", "\"minRiders\":1", "\"amount\":" + money(amount)));
	}

	static String journeys(int journeys, long max, int rides, long budget, String... more) {
		return input("COMMISSION_FREE_JOURNEY", budget, with(more, "\"metric\":\"COMPLETED_RIDES\"",
				"\"threshold\":" + rides, "\"period\":\"WHOLE\"", "\"minRiders\":1", "\"freeJourneys\":" + journeys,
				"\"maxAmount\":" + money(max), "\"validDays\":30"));
	}

	static String referral(int rides, long amount, long friend, long budget, String... more) {
		return input("REFERRAL", budget, with(more, "\"threshold\":" + rides, "\"amount\":" + money(amount),
				"\"friendAmount\":" + money(friend)));
	}

	/** Later members win, so that a test can replace one of the usual ones. */
	private static String[] with(String[] more, String... usual) {
		return java.util.stream.Stream.concat(java.util.Arrays.stream(usual)
			.filter(member -> java.util.Arrays.stream(more).noneMatch(other -> name(other).equals(name(member)))),
				java.util.Arrays.stream(more))
			.toArray(String[]::new);
	}

	private static String name(String member) {
		return member.substring(0, member.indexOf(':'));
	}

	UUID draft(String input) throws Exception {
		return UUID.fromString(read(admin(officer, "POST", "/programmes", input).andExpect(status().isCreated()),
				"$.programme.id"));
	}

	/** Written, requested and approved. */
	UUID running(String input) throws Exception {
		UUID id = draft(input);
		approve(requested(admin(officer, "POST", "/programmes/" + id + "/start-requests",
				"{\"version\":0,\"reason\":\"For the pilot\"}")))
			.andExpect(status().isOk());
		return id;
	}

	void raiseBudget(UUID programme, long budget) throws Exception {
		approve(requested(admin(officer, "POST", "/programmes/" + programme + "/budget-requests",
				"{\"budget\":%s,\"reason\":\"It works well\"}".formatted(money(budget)))))
			.andExpect(status().isOk());
	}

	static String requested(ResultActions answer) throws Exception {
		return read(answer.andExpect(status().isAccepted()), "$.id");
	}

	ResultActions approve(String approval) throws Exception {
		return call(approver.bearer(), "POST", "/admin/v1/approvals/" + approval + "/approve", "{\"version\":0}");
	}

	/** So that no other test is rewarded. */
	void endAll() {
		db.execute("UPDATE reward.programmes SET status = 'ENDED', out_of_budget = false, ended_at = now() "
				+ "WHERE status <> 'ENDED'");
	}

	/** {@code ACTIVE 300 of 1000}, in birr; out of budget: {@code PAUSED! …} */
	String state(UUID programme) {
		return db.resultQuery("SELECT status || CASE WHEN out_of_budget THEN '!' ELSE '' END || ' ' || "
				+ "budget_used_minor / 100 || ' of ' || budget_minor / 100 FROM reward.programmes WHERE id = ?", programme)
			.fetchOne(0, String.class);
	}

	/** {@code PAID 300} or {@code ACTIVE 2/5}, oldest first. */
	List<String> awards(UUID driverId) {
		return db.resultQuery("SELECT status || ' ' || coalesce((amount_minor / 100)::text, journeys_left || '/' || "
				+ "journeys_granted) FROM reward.driver_awards WHERE driver_id = ? ORDER BY issued_at, id", driverId)
			.fetch(0, String.class);
	}

	/** {@code CASHBACK 500 ACTIVE}, in santim, oldest first. */
	List<String> credits(UUID userId) {
		return db.resultQuery("SELECT source || ' ' || amount_minor || ' ' || status FROM reward.credits WHERE user_id = ? "
				+ "ORDER BY created_at, id", userId).fetch(0, String.class);
	}

	List<String> messages(UUID userId) {
		return db.resultQuery("SELECT type FROM notification.messages WHERE user_id = ? ORDER BY created_at, id", userId)
			.fetch(0, String.class);
	}

	// ------------------------------------------------------------------------------------------------ requests

	ResultActions admin(Staff staff, String method, String path, String json) throws Exception {
		return call(staff.bearer(), method, "/admin/v1/rewards" + path, json);
	}

	ResultActions call(String bearer, String method, String path, String json) throws Exception {
		var request = request(HttpMethod.valueOf(method), path).header(HttpHeaders.AUTHORIZATION, bearer)
			.header("Idempotency-Key", UUID.randomUUID().toString());
		if (json != null) {
			request.contentType(MediaType.APPLICATION_JSON).content(json);
		}
		return mvc.perform(request);
	}

	static <T> T read(ResultActions result, String path) throws Exception {
		return JsonPath.read(result.andReturn().getResponse().getContentAsString(StandardCharsets.UTF_8), path);
	}

}
