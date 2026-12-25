package com.condoride.api.ride.application;

import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.Callable;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;

import com.condoride.api.ride.application.RideEvents.RideStopPassed;
import com.condoride.api.ride.application.RideRuns.Progress;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.transaction.support.TransactionSynchronizationManager;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.clearInvocations;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** Location batches: latest position, passed stops, trail (technical design §15). */
class DriverLocationTests extends RunningRideTest {

	@Autowired
	RideTransitions transitions;

	private Instant now;

	@BeforeEach
	void time() {
		now = Instant.now().truncatedTo(ChronoUnit.MILLIS);
	}

	@Test
	void aBatchMovesTheCarAndPassesStops() throws Exception {
		UUID ride = started(900);
		reported(ride, point(1000, now.minusSeconds(600)), point(3050, now.minusSeconds(400)),
				point(3500, now.minusSeconds(300)), point(6500, now));
		Progress progress = progress(ride);
		assertThat(progress.position().offsetM()).isBetween(6480, 6520);
		assertThat(progress.position().stale()).isFalse();
		assertThat(progress.stops()).extracting(RideRuns.StopProgress::passed)
			.containsExactly(true, true, true, false, false);
		// The stop was left when the car was first seen beyond it, not when the batch arrived.
		assertThat(progress.stops().get(1).departedAt()).isEqualTo(now.minusSeconds(300));
		assertThat(progress.stops().get(2).departedAt()).isEqualTo(now);
		assertThat(progress.stops().get(3).eta()).isAfterOrEqualTo(now);
		assertThat(progress.stops().get(4).eta()).isAfter(progress.stops().get(3).eta());
		eventually(() -> passed(ride).equals(List.of(0, 1, 2)));
	}

	@Test
	void lateAndRepeatedBatchesNeverMoveTheCarBack() throws Exception {
		UUID ride = started(900);
		String[] batch = { point(2000, now.minusSeconds(100)), point(4000, now.minusSeconds(10)) };
		reported(ride, batch);
		reported(ride, batch);
		reported(ride, point(1000, now.minusSeconds(200)));
		assertThat(progress(ride).position().recordedAt()).isEqualTo(now.minusSeconds(10));
		assertThat(progress(ride).position().offsetM()).isBetween(3980, 4020);
		// A newer point further back (GPS noise, or a detour): shown where it is, the offset stays.
		reported(ride, point(3700, now));
		assertThat(progress(ride).position().recordedAt()).isEqualTo(now);
		assertThat(progress(ride).position().offsetM()).isBetween(3980, 4020);
		eventually(() -> passed(ride).equals(List.of(0, 1)));
	}

	@Test
	void theSameBatchSentManyTimesAtOnceCountsOnce() throws Exception {
		UUID ride = started(900);
		List<Callable<Integer>> phones = new ArrayList<>();
		for (int i = 0; i < 8; i++) {
			phones.add(() -> report(driver, ride, point(2000, now.minusSeconds(300)), point(6500, now)).andReturn()
				.getResponse()
				.getStatus());
		}
		assertThat(RideFixtures.together(phones)).containsOnly(204);
		assertThat(trail(ride)).isEqualTo(2);
		Thread.sleep(300);
		eventually(() -> passed(ride).equals(List.of(0, 1, 2)));
	}

	@Test
	void theTrailKeepsAPointPerHalfMinute() throws Exception {
		UUID ride = started(900);
		List<String> points = new ArrayList<>();
		for (int i = 0; i < 20; i++) {
			points.add(point(100 + i, now.minusSeconds(300 - i * 10)));
		}
		reported(ride, points.toArray(String[]::new));
		assertThat(trail(ride)).isEqualTo(7);
		// Between two that are there already.
		reported(ride, point(105, now.minusSeconds(285)));
		assertThat(trail(ride)).isEqualTo(7);
	}

	@Test
	void unusablePointsAreIgnored() throws Exception {
		UUID ride = started(600);
		reported(ride, point(3000, now.plusSeconds(180)), point(3000, now.minusSeconds(700)),
				point(3000, now.minusSeconds(90_000)));
		assertThat(progress(ride).position()).isNull();
		assertThat(trail(ride)).isZero();
		// Inaccurate: part of the trail, but the car does not move.
		reported(ride, point(LAT, 38.72, now, ",\"accuracyM\":101"));
		assertThat(progress(ride).position()).isNull();
		assertThat(trail(ride)).isEqualTo(1);
		// A phone clock that is a minute ahead.
		reported(ride, point(LAT, 38.71, now.plusSeconds(60), ",\"accuracyM\":100,\"headingDeg\":90.4,\"speedMps\":8.5"));
		assertThat(progress(ride).position().recordedAt()).isBeforeOrEqualTo(Instant.now());
		assertThat(progress(ride).position().headingDeg()).isEqualTo(90);
	}

	@Test
	void anImpossibleJumpPassesNothing() throws Exception {
		UUID ride = started(60);
		reported(ride, point(500, now.minusSeconds(15)));
		reported(ride, point(11_900, now));
		assertThat(progress(ride).stops().get(1).passed()).isFalse();
		assertThat(progress(ride).position().offsetM()).isBetween(480, 520);
	}

	@Test
	void aCarOnItsWayToTheFirstStopPassesNothing() throws Exception {
		UUID ride = ride(8);
		step(ride, "ready").andExpect(status().isOk());
		reported(ride, point(7000, Instant.now()));
		Progress before = progress(ride);
		assertThat(before.position().offsetM()).isZero();
		assertThat(before.stops()).noneMatch(RideRuns.StopProgress::passed);
		assertThat(before.stops().get(1).eta()).isAfterOrEqualTo(rides.find(ride).orElseThrow().departureAt());

		step(ride, "start").andExpect(status().isOk());
		reported(ride, point(200, Instant.now()));
		assertThat(progress(ride).stops()).extracting(RideRuns.StopProgress::passed)
			.containsExactly(true, false, false, false, false);
	}

	@Test
	void aCarAwayFromTheRouteIsShownButPassesNothing() throws Exception {
		UUID ride = started(900);
		reported(ride, point(LAT + 0.003, 38.75, now, ""));
		assertThat(progress(ride).position().lng()).isEqualTo(38.75);
		assertThat(progress(ride).stops().get(1).passed()).isFalse();
	}

	@Test
	void theRoadNetworkIsAskedAtMostEveryHalfMinuteAndNeverUnderALock() throws Exception {
		UUID ride = started(900);
		clearInvocations(routing);
		List<Boolean> transactions = new ArrayList<>();
		doAnswer(call -> {
			transactions.add(TransactionSynchronizationManager.isActualTransactionActive());
			return call.callRealMethod();
		}).when(routing).route(any());
		reported(ride, point(500, now.minusSeconds(20)));
		reported(ride, point(600, now.minusSeconds(10)));
		tx.executeWithoutResult(status -> {
			rides.lock(ride);
			assertThat(progress(ride).stops().get(1).eta()).isNotNull();
		});
		verify(routing, times(1)).route(any());
		assertThat(transactions).containsExactly(false);

		db.execute("UPDATE ride.ride_positions SET legs_requested_at = now() - interval '31 seconds' WHERE ride_id = ?", ride);
		reported(ride, point(700, now));
		verify(routing, times(2)).route(any());
	}

	@Test
	void aPositionDoesNotWaitForABookingThatHoldsTheRide() throws Exception {
		UUID ride = started(900);
		tx.executeWithoutResult(status -> {
			rides.lock(ride);
			try (var threads = Executors.newSingleThreadExecutor()) {
				threads.submit(() -> {
					reported(ride, point(500, now));
					return null;
				}).get(20, TimeUnit.SECONDS);
			}
			catch (Exception ex) {
				throw new IllegalStateException(ex);
			}
		});
		assertThat(progress(ride).position()).isNotNull();
	}

	@Test
	void thePositionIsForgottenHoweverTheRideEnds() throws Exception {
		UUID completed = started(60);
		reported(completed, point(100, now));
		assertThat(positions(completed)).isEqualTo(1);
		tx.executeWithoutResult(status -> runs.complete(completed, driver.id(), Instant.now()));

		driver = fixtures.driver();
		UUID cancelled = ride(8);
		step(cancelled, "ready").andExpect(status().isOk());
		reported(cancelled, point(100, Instant.now()));
		assertThat(positions(cancelled)).isEqualTo(1);
		step(cancelled, "cancel", "{\"reason\":\"broken down\"}").andExpect(status().isOk());

		assertGone(cancelled, "CANCELLED");
		driver = fixtures.driver();
		UUID notOperated = ride(8);
		step(notOperated, "ready").andExpect(status().isOk());
		reported(notOperated, point(100, Instant.now()));
		assertThat(positions(notOperated)).isEqualTo(1);
		db.execute("UPDATE ride.ride_positions SET recorded_at = now() - interval '11 minutes' WHERE ride_id = ?",
				notOperated);
		departsIn(notOperated, -61);
		transitions.run();
		assertGone(notOperated, "NOT_OPERATED");
		assertThat(statusOf(completed)).isEqualTo("COMPLETED");
		assertThat(positions(completed)).isZero();
	}

	/** Also not one that was let in before the ride ended and has to wait for the end to be committed. */
	@Test
	void aLateBatchCannotBringThePositionBack() throws Exception {
		UUID ride = started(60);
		reported(ride, point(100, now.minusSeconds(5)));
		try (var threads = Executors.newSingleThreadExecutor()) {
			Future<Integer> late = tx.execute(status -> {
				runs.complete(ride, driver.id(), Instant.now());
				Future<Integer> batch = threads
					.submit(() -> report(driver, ride, point(200, now)).andReturn().getResponse().getStatus());
				assertThatThrownBy(() -> batch.get(700, TimeUnit.MILLISECONDS)).isInstanceOf(TimeoutException.class);
				return batch;
			});
			assertThat(late.get(20, TimeUnit.SECONDS)).isEqualTo(409);
		}
		assertGone(ride, "COMPLETED");
	}

	/** What the booking module relies on when it checks a stop again under the lock. */
	@Test
	void stopsAreMarkedAsLeftUnderTheLockOfTheRide() throws Exception {
		UUID ride = started(900);
		try (var threads = Executors.newSingleThreadExecutor()) {
			Future<Integer> batch = tx.execute(status -> {
				rides.lock(ride);
				Future<Integer> waiting = threads
					.submit(() -> report(driver, ride, point(6500, now)).andReturn().getResponse().getStatus());
				assertThatThrownBy(() -> waiting.get(700, TimeUnit.MILLISECONDS)).isInstanceOf(TimeoutException.class);
				assertThat(left(ride)).isEqualTo(1);
				return waiting;
			});
			assertThat(batch.get(20, TimeUnit.SECONDS)).isEqualTo(204);
		}
		assertThat(left(ride)).isEqualTo(3);
		eventually(() -> passed(ride).equals(List.of(0, 1, 2)));
	}

	@Test
	void anOldPositionIsStaleAndLaterForgotten() throws Exception {
		UUID ride = started(900);
		reported(ride, point(500, now));
		db.execute("UPDATE ride.ride_positions SET recorded_at = now() - interval '61 seconds' WHERE ride_id = ?", ride);
		assertThat(progress(ride).position().stale()).isTrue();
		assertThat(progress(ride).stops().get(1).approximate()).isTrue();
		db.execute("UPDATE ride.ride_positions SET recorded_at = now() - interval '121 minutes' WHERE ride_id = ?", ride);
		assertThat(progress(ride).position()).isNull();
	}

	@Test
	void onlyTheDriverOfARunningRideReports() throws Exception {
		UUID ride = ride(8);
		report(driver, ride, point(0, now)).andExpect(status().isConflict())
			.andExpect(jsonPath("$.code").value("INVALID_STATE"));
		step(ride, "ready").andExpect(status().isOk());
		report(fixtures.driver(), ride, point(0, now)).andExpect(status().isNotFound());
		report(driver, ride).andExpect(status().isBadRequest());
		report(driver, ride, point(91, 38.7, now, "")).andExpect(status().isBadRequest());
		mvc.perform(post("/v1/driver/locations").header("Authorization", bearer(UUID.randomUUID()))
			.contentType("application/json")
			.content("{\"rideId\":\"" + ride + "\",\"points\":[" + point(0, now) + "]}"))
			.andExpect(status().isForbidden());
	}

	@Test
	void reportsAreRateLimited() throws Exception {
		UUID ride = started(60);
		for (int i = 0; i < 60; i++) {
			reported(ride, point(0, now.minusSeconds(7200)));
		}
		report(driver, ride, point(0, now)).andExpect(status().isTooManyRequests());
	}

	private Progress progress(UUID ride) {
		return runs.progress(List.of(ride)).get(ride);
	}

	private void assertGone(UUID ride, String status) throws Exception {
		assertThat(statusOf(ride)).isEqualTo(status);
		assertThat(positions(ride)).isZero();
		report(driver, ride, point(300, Instant.now())).andExpect(status().isConflict());
		assertThat(positions(ride)).isZero();
	}

	private int positions(UUID ride) {
		return ((Number) db.fetchValue("SELECT count(*) FROM ride.ride_positions WHERE ride_id = ?", ride)).intValue();
	}

	private int left(UUID ride) {
		return ((Number) db.fetchValue("SELECT count(*) FROM ride.ride_stops WHERE ride_id = ? AND departed_at IS NOT NULL",
				ride)).intValue();
	}

	private int trail(UUID ride) {
		return ((Number) db.fetchValue("SELECT count(*) FROM ride.ride_location_points WHERE ride_id = ?", ride)).intValue();
	}

	private List<Integer> passed(UUID ride) {
		return events.running(RideStopPassed.class)
			.stream()
			.filter(event -> event.rideId().equals(ride))
			.map(RideStopPassed::stopSeq)
			.sorted()
			.toList();
	}

}
