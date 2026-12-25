package com.condoride.api.ride.application;

import java.time.Instant;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.Callable;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;

import com.condoride.api.ride.application.RideEvents.RideNotOperated;
import com.condoride.api.ride.application.RidePassengers.Count;
import org.junit.jupiter.api.RepeatedTest;
import org.junit.jupiter.api.Test;
import org.quartz.JobKey;
import org.quartz.Scheduler;

import org.springframework.beans.factory.annotation.Autowired;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** What the clock does to rides (technical design §8.1, §11.2). */
class RideTransitionsTests extends RunningRideTest {

	private static final String CONDITIONAL = "\"departureCommitment\":\"CONDITIONAL\",\"minimumPassengers\":2";

	@Autowired
	RideTransitions transitions;

	@Autowired
	LocationPartitions partitions;

	@Autowired
	Scheduler scheduler;

	@Test
	void theJobsAreScheduled() throws Exception {
		assertThat(scheduler.checkExists(JobKey.jobKey("ride-transitions", "ride"))).isTrue();
		assertThat(scheduler.checkExists(JobKey.jobKey("location-partitions", "ride"))).isTrue();
	}

	@Test
	void boardingOpensByItselfAQuarterOfAnHourBefore() throws Exception {
		UUID ride = ride(17);
		transitions.run();
		assertThat(statusOf(ride)).isEqualTo("PUBLISHED");
		departsIn(ride, 14);
		transitions.run();
		assertThat(statusOf(ride)).isEqualTo("READY_TO_DEPART");
		assertThat(db.fetchValue("SELECT actor_type FROM ride.ride_status_history WHERE ride_id = ? AND to_status = "
				+ "'READY_TO_DEPART'", ride)).isEqualTo("SYSTEM");
	}

	@Test
	void aRideBelowItsMinimumDoesNotOperate() throws Exception {
		UUID ride = ride(31, CONDITIONAL);
		when(passengers.count(ride)).thenReturn(new Count(1, 5000, 0));
		transitions.run();
		assertThat(statusOf(ride)).isEqualTo("PUBLISHED");
		departsIn(ride, 29);
		transitions.run();
		assertThat(statusOf(ride)).isEqualTo("NOT_OPERATED");
		eventually(() -> notOperated(ride).size() == 1);
		assertThat(notOperated(ride).getFirst().reasonCode()).isEqualTo("MINIMUM_NOT_REACHED");
		assertThat(notOperated(ride).getFirst().from()).isEqualTo(RideStatus.PUBLISHED);
		fixtures.as(driver, get("/v1/driver/rides/" + ride), "")
			.andExpect(jsonPath("$.cancelReason").value("MINIMUM_NOT_REACHED"));
	}

	@Test
	void theDecisionIsMadeOnce() throws Exception {
		UUID ride = ride(29, CONDITIONAL);
		when(passengers.count(ride)).thenReturn(new Count(2, 5000, 0));
		transitions.run();
		when(passengers.count(ride)).thenReturn(new Count(0, 0, 0));
		transitions.run();
		assertThat(statusOf(ride)).isEqualTo("PUBLISHED");
	}

	@Test
	void aMinimumRevenueCountsToo() throws Exception {
		UUID ride = ride(29, CONDITIONAL + ",\"minimumJourneyRevenue\":{\"amountMinor\":9000,\"currency\":\"ETB\"}");
		when(passengers.count(ride)).thenReturn(new Count(2, 8999, 0));
		transitions.run();
		assertThat(statusOf(ride)).isEqualTo("NOT_OPERATED");
	}

	@Test
	void aDriverWhoOperatesAnywayKeepsTheRide() throws Exception {
		UUID ride = ride(40, CONDITIONAL);
		step(ride, "operate-anyway").andExpect(status().isOk());
		departsIn(ride, 20);
		transitions.run();
		assertThat(statusOf(ride)).isEqualTo("PUBLISHED");
	}

	@Test
	void aRideThatNobodyStartedIsClosedAfterAnHour() throws Exception {
		UUID ride = ride(-59);
		transitions.run();
		assertThat(statusOf(ride)).isEqualTo("READY_TO_DEPART");
		departsIn(ride, -61);
		transitions.run();
		assertThat(statusOf(ride)).isEqualTo("NOT_OPERATED");
		eventually(() -> notOperated(ride).size() == 1);
		assertThat(notOperated(ride).getFirst().reasonCode()).isEqualTo("NOT_STARTED");
	}

	@Test
	void aRideWithSomebodyOnBoardOrAMovingCarIsOnlyWarnedAbout() throws Exception {
		UUID boarded = ride(-61);
		when(passengers.count(boarded)).thenReturn(new Count(1, 5000, 1));
		transitions.run();
		assertThat(statusOf(boarded)).isEqualTo("PUBLISHED");
		Object warned = db.fetchValue("SELECT late_warned_at FROM ride.rides WHERE id = ?", boarded);
		assertThat(warned).isNotNull();
		transitions.run();
		assertThat(db.fetchValue("SELECT late_warned_at FROM ride.rides WHERE id = ?", boarded)).isEqualTo(warned);

		driver = fixtures.driver();
		UUID moving = ride(5);
		step(moving, "ready").andExpect(status().isOk());
		reported(moving, point(0, Instant.now()));
		departsIn(moving, -61);
		transitions.run();
		assertThat(statusOf(moving)).isEqualTo("READY_TO_DEPART");
		db.execute("UPDATE ride.ride_positions SET recorded_at = now() - interval '11 minutes' WHERE ride_id = ?", moving);
		transitions.run();
		assertThat(statusOf(moving)).isEqualTo("NOT_OPERATED");
	}

	@Test
	void anOverdueRideIsNeverCompletedByTheClock() throws Exception {
		UUID ride = started(60);
		departsIn(ride, -4 * 60);
		// The booking module looks at the stops the start has passed and may hold the ride: such a round skips it.
		eventually(() -> {
			transitions.run();
			return db.fetchValue("SELECT late_warned_at FROM ride.rides WHERE id = ?", ride) != null;
		});
		transitions.run();
		assertThat(statusOf(ride)).isEqualTo("IN_PROGRESS");
	}

	@Test
	void aRideThatSomebodyHoldsWaitsForTheNextRound() throws Exception {
		UUID held = ride(10);
		driver = fixtures.driver();
		UUID free = ride(10);
		CountDownLatch locked = new CountDownLatch(1);
		CountDownLatch done = new CountDownLatch(1);
		try (var threads = Executors.newSingleThreadExecutor()) {
			var holder = threads.submit(() -> tx.executeWithoutResult(status -> {
				rides.lock(held);
				locked.countDown();
				try {
					done.await();
				}
				catch (InterruptedException ex) {
					Thread.currentThread().interrupt();
				}
			}));
			locked.await();
			transitions.run();
			assertThat(statusOf(held)).isEqualTo("PUBLISHED");
			assertThat(statusOf(free)).isEqualTo("READY_TO_DEPART");
			done.countDown();
			holder.get();
		}
		transitions.run();
		assertThat(statusOf(held)).isEqualTo("READY_TO_DEPART");
	}

	@RepeatedTest(3)
	void aLateStartAgainstTheClockHasOneWinner() throws Exception {
		UUID ride = ride(-61);
		List<Callable<Integer>> both = List.of(() -> step(ride, "start").andReturn().getResponse().getStatus(), () -> {
			transitions.run();
			return 0;
		});
		int started = RideFixtures.together(both).getFirst();
		assertThat(started).isIn(200, 409);
		assertThat(statusOf(ride)).isEqualTo(started == 200 ? "IN_PROGRESS" : "NOT_OPERATED");
		Thread.sleep(300);
		assertThat(notOperated(ride)).hasSizeLessThanOrEqualTo(started == 200 ? 0 : 1);
	}

	@Test
	void oldPartitionsOfTheTrailAreDropped() {
		assertThat(partitionNames()).hasSizeGreaterThanOrEqualTo(4);
		db.execute("CREATE TABLE ride.ride_location_points_2020_01 PARTITION OF ride.ride_location_points "
				+ "FOR VALUES FROM ('2020-01-01T00:00:00Z') TO ('2020-02-01T00:00:00Z')");
		List<String> before = partitionNames();
		partitions.maintain();
		partitions.maintain();
		assertThat(partitionNames()).hasSize(before.size() - 1).doesNotContain("ride_location_points_2020_01");
	}

	private List<String> partitionNames() {
		return db.fetch("SELECT inhrelid::regclass::text FROM pg_inherits WHERE inhparent = 'ride.ride_location_points'::regclass")
			.map(row -> row.get(0, String.class).replace("ride.", ""));
	}

	private List<RideNotOperated> notOperated(UUID ride) {
		return events.running(RideNotOperated.class).stream().filter(event -> event.rideId().equals(ride)).toList();
	}

}
