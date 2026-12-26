package com.condoride.api.booking.application;

import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import com.condoride.api.booking.application.BookingApi.Passenger;
import com.condoride.api.platform.security.AccessTokens;
import com.condoride.api.ride.application.PublishedRides.Published;
import com.condoride.api.ride.application.RideFixtures;
import com.condoride.api.ride.application.RideFixtures.Driver;
import com.condoride.api.ride.application.RideFixtures.Route;
import org.jooq.DSLContext;

import org.springframework.http.HttpHeaders;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** Schedules of drivers and the passengers who repeat a seat on them, over HTTP. */
final class RepeatApi {

	static final int EVERY_DAY = 127;

	private static final String PATH = "/v1/recurring-seat-bookings";

	/** The day after tomorrow: still free to cancel, whenever the tests run. */
	static final LocalDate FIRST = RideFixtures.today().plusDays(2);

	final BookingApi bookings;

	private final RideFixtures fixtures;

	RepeatApi(MockMvc mvc, DSLContext db, AccessTokens tokens) {
		this.bookings = new BookingApi(mvc, db, tokens);
		this.fixtures = new RideFixtures(mvc, db, tokens);
	}

	/** Every day at 07:00 from {@link #FIRST} on. */
	record Schedule(UUID id, Driver driver, Route route) {
	}

	Schedule schedule(int days, int seats) throws Exception {
		Driver driver = fixtures.driver();
		Route route = fixtures.route();
		String json = """
				{"vehicleId":"%s","routeVersionId":"%s","daysOfWeek":[1,2,3,4,5,6,7],"departureTime":"07:00",\
				"seatsOffered":%d,"paymentMethods":["CASH"],"validFrom":"%s","validUntil":"%s"}""".formatted(driver.vehicle(),
				route.versionId(), seats, FIRST, FIRST.plusDays(days - 1));
		return new Schedule(UUID.fromString(BookingApi.read(
				fixtures.as(driver, post("/v1/driver/recurring-schedules"), json).andExpect(status().isCreated()),
				"$.schedule.id")), driver, route);
	}

	void change(Schedule schedule, String json) throws Exception {
		fixtures.as(schedule.driver(), patch("/v1/driver/recurring-schedules/" + schedule.id()), json)
			.andExpect(status().isOk());
	}

	/** Publishes the rides up to this day, each with its event. */
	void extend(Schedule schedule, int days) throws Exception {
		change(schedule, "{\"validUntil\":\"%s\"}".formatted(FIRST.plusDays(days - 1)));
	}

	Published ride(Schedule schedule, int day) {
		UUID id = bookings.db
			.resultQuery("SELECT id FROM ride.rides WHERE schedule_id = ? AND occurrence_date = ?::date", schedule.id(),
					FIRST.plusDays(day).toString())
			.fetchOne(0, UUID.class);
		return new Published(id, schedule.driver().id(), schedule.driver().bearer(), schedule.driver().vehicle(),
				schedule.route().id(), schedule.route().places(), RideFixtures.addis(FIRST.plusDays(day), "07:00"));
	}

	// ------------------------------------------------------------------------------------------------ passengers

	ResultActions preview(Passenger passenger, Schedule schedule, UUID rideId, int seats, Integer days) throws Exception {
		List<UUID> places = schedule.route().places();
		return bookings.send(passenger, post(PATH + "/preview"), """
				{"rideId":"%s","pickupPlaceId":"%s","dropoffPlaceId":"%s","seats":%d,"daysOfWeek":%s}""".formatted(rideId,
				places.get(0), places.get(4), seats, days));
	}

	/** What a preview answers, for {@link #create}. */
	long price(Passenger passenger, Schedule schedule, int seats) throws Exception {
		return BookingApi.<Number>read(preview(passenger, schedule, ride(schedule, 0).id(), seats, null)
			.andExpect(status().isOk()), "$.payablePerDay.amountMinor").longValue();
	}

	static String request(Schedule schedule, int seats, int days, String time, long payable) {
		List<UUID> places = schedule.route().places();
		return """
				{"scheduleId":"%s","pickupPlaceId":"%s","dropoffPlaceId":"%s","seats":%d,"daysOfWeek":%d,\
				"paymentMethod":"CASH","agreedDepartureTime":"%s",\
				"agreedPayable":{"amountMinor":%d,"currency":"ETB"}}""".formatted(schedule.id(), places.get(0),
				places.get(4), seats, days, time, payable);
	}

	ResultActions create(Passenger passenger, String json, String key) throws Exception {
		return bookings.send(passenger, post(PATH).header("Idempotency-Key", key), json);
	}

	ResultActions create(Passenger passenger, String json) throws Exception {
		return create(passenger, json, UUID.randomUUID().toString());
	}

	UUID repeated(Passenger passenger, Schedule schedule, int days) throws Exception {
		return UUID.fromString(BookingApi.read(
				create(passenger, request(schedule, 1, days, "07:00", price(passenger, schedule, 1)))
					.andExpect(status().isCreated()),
				"$.id"));
	}

	ResultActions list(Passenger passenger) throws Exception {
		return bookings.send(passenger, get(PATH), "");
	}

	ResultActions view(Passenger passenger, UUID id) throws Exception {
		return bookings.send(passenger, get(PATH + "/" + id), "");
	}

	ResultActions patched(Passenger passenger, UUID id, String json) throws Exception {
		return bookings.send(passenger, patch(PATH + "/" + id), json);
	}

	ResultActions patched(Passenger passenger, UUID id, String json, int version) throws Exception {
		return bookings.send(passenger, patch(PATH + "/" + id).header(HttpHeaders.IF_MATCH, "\"" + version + "\""), json);
	}

	ResultActions skip(Passenger passenger, UUID id, Object day) throws Exception {
		return bookings.send(passenger, put(PATH + "/" + id + "/skips/" + day), "");
	}

	ResultActions unskip(Passenger passenger, UUID id, Object day) throws Exception {
		return bookings.send(passenger, delete(PATH + "/" + id + "/skips/" + day), "");
	}

	// ------------------------------------------------------------------------------------------------ answers and rows

	/** {@code BOOKED}, {@code MISSED FULL} … of each day in the answer, in order. */
	static List<String> states(ResultActions result) throws Exception {
		return BookingApi.<List<Map<String, Object>>>read(result.andExpect(status().is2xxSuccessful()), "$.days")
			.stream()
			.map(day -> day.get("state") + (day.containsKey("reason") ? " " + day.get("reason") : ""))
			.toList();
	}

	List<String> states(Passenger passenger, UUID id) throws Exception {
		return states(view(passenger, id));
	}

	/** Active bookings it has made, soonest first. */
	List<UUID> booked(UUID id) {
		return bookings.db.resultQuery("SELECT id FROM booking.bookings WHERE recurring_seat_booking_id = ? "
				+ "AND status = 'CONFIRMED' ORDER BY pickup_at", id).fetch(0, UUID.class);
	}

	/** As if cancelling had been free only until long before departure. */
	void late(UUID bookingId) {
		bookings.db.execute("UPDATE booking.bookings SET policy_versions = jsonb_set(policy_versions, "
				+ "'{cancellation,freeUntilMinutes}', '100000') WHERE id = ?", bookingId);
	}

	/** Another passenger takes every seat of the ride. */
	UUID fill(Schedule schedule, int day, Passenger other, int seats) throws Exception {
		return bookings.booked(other, ride(schedule, day), 0, 4, seats);
	}

	void cancel(Passenger passenger, UUID bookingId) throws Exception {
		bookings.cancel(passenger, bookingId, bookings.token(passenger, bookingId)).andExpect(status().isOk());
	}


}
