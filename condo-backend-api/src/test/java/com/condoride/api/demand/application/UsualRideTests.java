package com.condoride.api.demand.application;

import java.time.DayOfWeek;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.time.ZonedDateTime;
import java.time.temporal.ChronoUnit;
import java.util.Optional;
import java.util.UUID;

import com.condoride.api.IntegrationTest;
import com.condoride.api.demand.application.DemandFixtures.Passenger;
import com.condoride.api.platform.security.AccessTokens;
import com.condoride.api.platform.time.TimeConfig;
import com.condoride.api.ride.application.RideFixtures;
import com.condoride.api.ride.application.RideFixtures.Driver;
import org.jooq.DSLContext;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;

import static com.condoride.api.ride.application.RideFixtures.morning;
import static com.condoride.api.ride.application.RideFixtures.today;
import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** "Book again": a ride like the last ones, on the next day that fits. It books nothing (AC-06). */
@IntegrationTest
class UsualRideTests {

	@Autowired
	MockMvc mvc;

	@Autowired
	DSLContext db;

	@Autowired
	AccessTokens tokens;

	private DemandFixtures demand;

	private Passenger hana;

	private Driver driver;

	/** An hour ago by the clock, or midnight, so that today's has passed; on a day like tomorrow. */
	private Instant rode;

	private Instant again;

	@BeforeEach
	void setUp() {
		demand = new DemandFixtures(mvc, db, tokens);
		hana = demand.passenger();
		driver = demand.rides.driver();
		LocalTime now = LocalTime.now(TimeConfig.ADDIS_ABABA);
		// In the first hour of a day, an hour ago was yesterday: that time of today is still to come.
		LocalTime time = now.getHour() == 0 ? LocalTime.MIDNIGHT : now.minusHours(1).truncatedTo(ChronoUnit.MINUTES);
		LocalDate tomorrow = today().plusDays(1);
		LocalDate day = today().minusDays(1);
		while (weekend(day) != weekend(tomorrow)) {
			day = day.minusDays(1);
		}
		rode = at(day, time);
		again = at(tomorrow, time);
	}

	@Test
	void theLastRideIsOfferedAgainAndNothingIsBooked() throws Exception {
		usual().andExpect(jsonPath("$.offer").doesNotExist());
		rode(driver, rode, 2);
		usual().andExpect(jsonPath("$.offer").doesNotExist());

		UUID ride = demand.published(driver, again, 3);
		usual().andExpect(jsonPath("$.offer.ride.rideId").value(ride.toString()))
			.andExpect(jsonPath("$.offer.ride.pickup.placeId").value(demand.stop(0).toString()))
			.andExpect(jsonPath("$.offer.ride.dropoff.placeId").value(demand.stop(4).toString()))
			.andExpect(jsonPath("$.offer.seats").value(2))
			.andExpect(jsonPath("$.offer.lastRodeAt").value(rode.toString()));
		assertThat(db.fetchValue("SELECT count(*) FROM booking.bookings WHERE booker_user_id = ? AND ride_id = ?", hana.id(),
				ride)).isEqualTo(0L);
		assertThat(db.fetchValue("SELECT count(*) FROM demand.match_searches WHERE passenger_user_id = ?", hana.id()))
			.as("nobody searched").isEqualTo(0L);

		// Booked: there is nothing left to offer for that time.
		demand.booked(hana, ride, 0, 4, 2);
		usual().andExpect(jsonPath("$.offer").doesNotExist());
	}

	@Test
	void theSameDriverGoesFirstAndThenTheNearestTime() throws Exception {
		rode(driver, rode, 1);
		UUID later = demand.published(demand.rides.driver(), again.plusSeconds(20 * 60), 3);
		usual().andExpect(jsonPath("$.offer.ride.rideId").value(later.toString()));
		UUID sooner = demand.published(demand.rides.driver(), again.plusSeconds(5 * 60), 3);
		usual().andExpect(jsonPath("$.offer.ride.rideId").value(sooner.toString()));
		UUID same = demand.published(driver, again.plusSeconds(25 * 60), 3);
		usual().andExpect(jsonPath("$.offer.ride.rideId").value(same.toString()));
	}

	@Test
	void aRideWithTooFewSeatsOrAtAnotherTimeIsNotOffered() throws Exception {
		rode(driver, rode, 2);
		demand.published(driver, again, 1);
		demand.published(demand.rides.driver(), again.plusSeconds(45 * 60), 4);
		usual().andExpect(jsonPath("$.offer").doesNotExist());
	}

	@Test
	void onlyOwnCompletedRidesOfTheLastTwoWeeksCount() throws Exception {
		UUID booking = rode(driver, rode, 1);
		demand.published(driver, again, 3);
		demand.send(demand.passenger(), get("/v1/me/usual-ride"), "").andExpect(jsonPath("$.offer").doesNotExist());
		usual().andExpect(jsonPath("$.offer.ride").exists());
		db.execute("UPDATE booking.bookings SET status = 'NO_SHOW', dropped_off_at = NULL WHERE id = ?", booking);
		usual().andExpect(jsonPath("$.offer").doesNotExist());
		db.execute("UPDATE booking.bookings SET status = 'COMPLETED', dropped_off_at = now(), "
				+ "pickup_at = pickup_at - interval '21 days', "
				+ "dropoff_at = dropoff_at - interval '21 days' WHERE id = ?", booking);
		usual().andExpect(jsonPath("$.offer").doesNotExist());
	}

	@ParameterizedTest
	@CsvSource(nullValues = "none", value = {
			// 21 December 2026 is a Monday.
			"2026-12-21T07:00, 2026-12-21T20:00, 2026-12-22T07:00", "2026-12-22T17:30, 2026-12-23T08:00, 2026-12-23T17:30",
			"2026-12-25T07:00, 2026-12-25T20:00, 2026-12-28T07:00", "2026-12-25T07:00, 2026-12-27T09:00, 2026-12-28T07:00",
			"2026-12-19T10:00, 2026-12-26T08:00, 2026-12-26T10:00", "2026-12-26T10:00, 2026-12-26T12:00, 2026-12-27T10:00",
			"2026-12-20T10:00, 2026-12-21T08:00, none" })
	void workingDaysFollowWorkingDaysAndWeekendsWeekends(String then, String now, String next) {
		assertThat(UsualRides.nextTime(local(then), local(now).toInstant()))
			.isEqualTo(Optional.ofNullable(next).map(text -> local(text).toInstant()));
	}

	private static ZonedDateTime local(String text) {
		return LocalDateTime.parse(text).atZone(TimeConfig.ADDIS_ABABA);
	}

	private static Instant at(LocalDate day, LocalTime time) {
		return day.atTime(time).atZone(TimeConfig.ADDIS_ABABA).toInstant();
	}

	private static boolean weekend(LocalDate day) {
		return day.getDayOfWeek() == DayOfWeek.SATURDAY || day.getDayOfWeek() == DayOfWeek.SUNDAY;
	}

	/** From the first to the last stop. Booked for a ride next week, then put into the past. */
	private UUID rode(Driver by, Instant pickupAt, int seats) throws Exception {
		UUID booking = demand.booked(hana, demand.published(by, morning(6), 4), 0, 4, seats);
		demand.completed(booking);
		db.execute("UPDATE booking.bookings SET pickup_at = ?::timestamptz, dropoff_at = ?::timestamptz WHERE id = ?",
				pickupAt.toString(), pickupAt.plusSeconds(RideFixtures.DURATION_S).toString(), booking);
		return booking;
	}

	private ResultActions usual() throws Exception {
		return demand.send(hana, get("/v1/me/usual-ride"), "").andExpect(status().isOk());
	}

}
