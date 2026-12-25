package com.condoride.api.ride.application;

import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.Callable;

import com.condoride.api.platform.web.problem.ApiException;
import com.condoride.api.ride.application.RideEvents.RideCompleted;
import com.condoride.api.ride.application.RideEvents.RideReadyToDepart;
import com.condoride.api.ride.application.RideEvents.RideStarted;
import com.condoride.api.ride.application.RideEvents.RideStopPassed;
import org.junit.jupiter.api.RepeatedTest;
import org.junit.jupiter.api.Test;

import org.springframework.transaction.IllegalTransactionStateException;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** Ready, start, operate anyway and the steps other modules trigger (technical design §8.1). */
class RideOperationsTests extends RunningRideTest {

	@Test
	void boardingOpensAnHourBeforeTheDepartureAndRepeatingItIsHarmless() throws Exception {
		UUID ride = ride(62);
		fixtures.as(driver, get("/v1/driver/rides/" + ride), "")
			.andExpect(jsonPath("$.canReady").value(false))
			.andExpect(jsonPath("$.canStart").value(false));
		step(ride, "ready").andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("INVALID_STATE"));

		departsIn(ride, 59);
		fixtures.as(driver, get("/v1/driver/rides/" + ride), "").andExpect(jsonPath("$.canReady").value(true));
		step(ride, "ready").andExpect(status().isOk())
			.andExpect(jsonPath("$.status").value("READY_TO_DEPART"))
			.andExpect(jsonPath("$.canReady").value(false))
			.andExpect(jsonPath("$.startedAt").doesNotExist());
		step(ride, "ready").andExpect(status().isOk()).andExpect(jsonPath("$.status").value("READY_TO_DEPART"));

		eventually(() -> count(RideReadyToDepart.class, ride) == 1);
		assertThat(db.fetchValue("SELECT count(*) FROM ride.ride_status_history WHERE ride_id = ? AND to_status = "
				+ "'READY_TO_DEPART' AND actor_type = 'DRIVER'", ride)).isEqualTo(1L);
	}

	@Test
	void startingLeavesTheFirstPickupStop() throws Exception {
		UUID ride = ride(11);
		step(ride, "ready").andExpect(status().isOk()).andExpect(jsonPath("$.canStart").value(false));
		step(ride, "start").andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("INVALID_STATE"));

		departsIn(ride, 9);
		step(ride, "start").andExpect(status().isOk())
			.andExpect(jsonPath("$.status").value("IN_PROGRESS"))
			.andExpect(jsonPath("$.startedAt").exists())
			.andExpect(jsonPath("$.canStart").value(false))
			.andExpect(jsonPath("$.stops[0].arrivedAt").exists())
			.andExpect(jsonPath("$.stops[0].departedAt").exists())
			.andExpect(jsonPath("$.stops[1].departedAt").doesNotExist());
		eventually(() -> count(RideStarted.class, ride) == 1 && passed(ride).equals(List.of(0)));

		step(ride, "start").andExpect(status().isConflict());
		step(ride, "ready").andExpect(status().isConflict());
		step(ride, "cancel", "{\"reason\":\"too late\"}").andExpect(status().isConflict());
	}

	@Test
	void aRideCanStartWithoutHavingBeenMadeReadyAndFromALaterFirstPickup() throws Exception {
		UUID ride = ride(5, RideFixtures.locations(RideFixtures.location(route.places().get(1), true, false, true),
				RideFixtures.location(route.places().get(4), false, true, false)));
		when(passengers.notResolvedAt(ride, 1)).thenReturn(List.of());
		step(ride, "start").andExpect(status().isOk())
			.andExpect(jsonPath("$.stops[1].departedAt").exists())
			.andExpect(jsonPath("$.stops[2].departedAt").doesNotExist());
		eventually(() -> passed(ride).equals(List.of(0, 1)));
	}

	@Test
	void anArrivalAlreadyReportedStays() throws Exception {
		UUID ride = ride(5);
		step(ride, "ready").andExpect(status().isOk());
		Instant arrived = Instant.now().minusSeconds(60).truncatedTo(ChronoUnit.SECONDS);
		tx.executeWithoutResult(status -> runs.arrived(ride, 0, arrived));
		step(ride, "start").andExpect(jsonPath("$.stops[0].arrivedAt").value(arrived.toString()));
	}

	@Test
	void openPassengersAtTheFirstStopKeepTheRideFromStarting() throws Exception {
		UUID ride = ride(5);
		UUID booking = UUID.randomUUID();
		when(passengers.notResolvedAt(ride, 0)).thenReturn(List.of(booking));
		step(ride, "start").andExpect(status().isConflict())
			.andExpect(jsonPath("$.code").value("BOOKINGS_UNRESOLVED"))
			.andExpect(jsonPath("$.bookingIds[0]").value(booking.toString()));
		assertThat(statusOf(ride)).isEqualTo("PUBLISHED");
	}

	@Test
	void aDriverWhoIsNoLongerEligibleCannotStart() throws Exception {
		UUID ride = ride(5);
		fixtures.setExpiry(driver.id(), "DRIVING_LICENCE", RideFixtures.today().minusDays(2));
		step(ride, "start").andExpect(status().isForbidden()).andExpect(jsonPath("$.code").value("DRIVER_NOT_ELIGIBLE"));
	}

	@Test
	void theTimeOfThePhoneCountsWhenItCanBeRight() throws Exception {
		UUID ride = ride(5);
		Instant pressed = Instant.now().minusSeconds(120).truncatedTo(ChronoUnit.SECONDS);
		step(ride, "start", "{\"deviceRecordedAt\":\"" + pressed + "\"}")
			.andExpect(jsonPath("$.startedAt").value(pressed.toString()));

		driver = fixtures.driver();
		UUID other = ride(5);
		Instant before = Instant.now();
		step(other, "start", "{\"deviceRecordedAt\":\"" + pressed.minusSeconds(7200) + "\"}").andExpect(status().isOk());
		assertThat(db.fetchValue("SELECT started_at >= ?::timestamptz - interval '1 second' FROM ride.rides WHERE id = ?",
				before.toString(), other)).isEqualTo(true);
	}

	@Test
	void somebodyElsesRideDoesNotExist() throws Exception {
		UUID ride = ride(5);
		for (String step : List.of("ready", "start", "operate-anyway")) {
			fixtures.as(fixtures.driver(), post("/v1/driver/rides/" + ride + "/" + step), "{}")
				.andExpect(status().isNotFound());
		}
	}

	@Test
	void onlyAConditionalRideBeforeItsDecisionCanOperateAnyway() throws Exception {
		step(ride(50), "operate-anyway").andExpect(status().isConflict());

		driver = fixtures.driver();
		UUID ride = ride(40, "\"departureCommitment\":\"CONDITIONAL\",\"minimumPassengers\":2");
		fixtures.as(driver, get("/v1/driver/rides/" + ride), "").andExpect(jsonPath("$.operateAnyway").value(false));
		step(ride, "operate-anyway").andExpect(status().isOk()).andExpect(jsonPath("$.operateAnyway").value(true));
		departsIn(ride, 20);
		step(ride, "operate-anyway").andExpect(status().isOk());

		driver = fixtures.driver();
		UUID late = ride(29, "\"departureCommitment\":\"CONDITIONAL\",\"minimumPassengers\":2");
		step(late, "operate-anyway").andExpect(status().isConflict());
	}

	@RepeatedTest(3)
	void startingAndCancellingAtTheSameTimeHasOneWinner() throws Exception {
		UUID ride = ride(5);
		List<Callable<Integer>> steps = List.of(
				() -> step(ride, "start").andReturn().getResponse().getStatus(),
				() -> step(ride, "cancel", "{\"reason\":\"broken down\"}").andReturn().getResponse().getStatus());
		List<Integer> results = RideFixtures.together(steps);
		assertThat(results).containsExactlyInAnyOrder(200, 409);
		assertThat(statusOf(ride)).isEqualTo(results.getFirst() == 200 ? "IN_PROGRESS" : "CANCELLED");
		assertThat(db.fetchValue("SELECT count(*) FROM ride.ride_status_history WHERE ride_id = ?", ride)).isEqualTo(2L);
	}

	@Test
	void leavingAStopLeavesEveryOneBeforeItOnce() throws Exception {
		UUID ride = started(600);
		Instant at = Instant.now().truncatedTo(ChronoUnit.SECONDS);
		tx.executeWithoutResult(status -> runs.departed(ride, 2, at));
		tx.executeWithoutResult(status -> runs.departed(ride, 2, at.plusSeconds(5)));
		tx.executeWithoutResult(status -> runs.arrived(ride, 1, at.plusSeconds(5)));
		eventually(() -> passed(ride).equals(List.of(0, 1, 2)));
		fixtures.as(driver, get("/v1/driver/rides/" + ride), "")
			.andExpect(jsonPath("$.stops[1].arrivedAt").value(at.toString()))
			.andExpect(jsonPath("$.stops[2].departedAt").value(at.toString()));
	}

	@Test
	void stepsThatDoNotFitAreRefused() throws Exception {
		UUID ride = ride(5);
		Instant now = Instant.now();
		assertCode("INVALID_STATE", () -> runs.arrived(ride, 0, now));
		step(ride, "ready").andExpect(status().isOk());
		assertCode("INVALID_STATE", () -> runs.departed(ride, 0, now));
		assertCode("INVALID_STATE", () -> runs.complete(ride, driver.id(), now));
		assertCode("NOT_FOUND", () -> runs.arrived(ride, 9, now));
		assertCode("NOT_FOUND", () -> runs.complete(ride, UUID.randomUUID(), now));
		assertThatThrownBy(() -> runs.arrived(ride, 0, now)).isInstanceOf(IllegalTransactionStateException.class);
	}

	@Test
	void completingEndsTheRideAndForgetsWhereTheCarIs() throws Exception {
		UUID ride = started(60);
		reported(ride, point(300, Instant.now()));
		assertThat(runs.progress(List.of(ride)).get(ride).position()).isNotNull();
		tx.executeWithoutResult(status -> runs.complete(ride, driver.id(), Instant.now()));
		eventually(() -> count(RideCompleted.class, ride) == 1);
		assertThat(runs.progress(List.of(ride))).isEmpty();
		assertThat(db.fetchValue("SELECT count(*) FROM ride.ride_positions WHERE ride_id = ?", ride)).isEqualTo(0L);
		fixtures.as(driver, get("/v1/driver/rides/" + ride), "")
			.andExpect(jsonPath("$.status").value("COMPLETED"))
			.andExpect(jsonPath("$.completedAt").exists());
	}

	private void assertCode(String code, Runnable step) {
		assertThatThrownBy(() -> tx.executeWithoutResult(status -> step.run()))
			.isInstanceOfSatisfying(ApiException.class, ex -> assertThat(ex.code().name()).isEqualTo(code));
	}

	private List<Integer> passed(UUID ride) {
		return events.running(RideStopPassed.class)
			.stream()
			.filter(event -> event.rideId().equals(ride))
			.map(RideStopPassed::stopSeq)
			.sorted()
			.toList();
	}

	private long count(Class<?> type, UUID ride) {
		return events.running(type).stream().filter(event -> event.toString().contains("rideId=" + ride)).count();
	}

}
