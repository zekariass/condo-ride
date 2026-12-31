package com.condoride.api.booking.application;

import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

import com.condoride.api.booking.application.ArrivalTime.Decision;
import com.condoride.api.ride.application.RideRuns.Position;
import com.condoride.api.ride.application.RideRuns.Progress;
import com.condoride.api.ride.application.RideRuns.StopProgress;
import com.condoride.api.ride.application.RideStatus;
import org.junit.jupiter.api.Test;

import static com.condoride.api.ride.application.RideStatus.IN_PROGRESS;
import static com.condoride.api.ride.application.RideStatus.READY_TO_DEPART;
import static org.assertj.core.api.Assertions.assertThat;

/** The passenger was told 07:30 and hears it 3 minutes before the vehicle comes. */
class ArrivalTimeTest {

	private static final Instant PLAN = at("07:30:00");

	private static final Instant LONG_AGO = PLAN.minus(Duration.ofDays(1));

	private static final UUID ID = UUID.randomUUID();

	private static Instant at(String time) {
		return Instant.parse("2026-12-28T" + time + "Z");
	}

	private static Progress run(RideStatus status, StopProgress stop, Boolean stale) {
		Position position = stale == null ? null : new Position(9.01, 38.7, null, PLAN, 0, stale);
		return new Progress(ID, status, null, position, List.of(stop));
	}

	private static StopProgress ahead(String eta, boolean approximate) {
		return new StopProgress(1, ID, false, null, null, at(eta), approximate, null);
	}

	private static ArrivalTime of(Progress run, Duration earlier, Instant confirmedAt, String now) {
		return ArrivalTime.of(run, 1, PLAN, earlier, Duration.ofMinutes(3), confirmedAt, at(now));
	}

	private static ArrivalTime of(Progress run, String now) {
		return of(run, Duration.ZERO, LONG_AGO, now);
	}

	@Test
	void onItsWayTheEstimateCounts() {
		Progress late = run(IN_PROGRESS, ahead("07:40:00", false), false);
		assertThat(of(late, "07:36:59").decision()).isEqualTo(Decision.WAIT);
		assertThat(of(late, "07:37:00")).isEqualTo(new ArrivalTime(Decision.ARRIVING, at("07:40:00")));
		Progress early = run(IN_PROGRESS, ahead("07:25:00", false), false);
		assertThat(of(early, "07:22:00")).isEqualTo(new ArrivalTime(Decision.ARRIVING, at("07:25:00")));
	}

	@Test
	void beforeTheStartNeverBeforeThePlan() {
		Progress nextDoor = run(READY_TO_DEPART, ahead("07:21:00", false), false);
		assertThat(of(nextDoor, "07:20:00").decision()).isEqualTo(Decision.WAIT);
		assertThat(of(nextDoor, "07:27:00")).isEqualTo(new ArrivalTime(Decision.ARRIVING, PLAN));
		Progress late = run(READY_TO_DEPART, ahead("07:35:00", false), false);
		assertThat(of(late, "07:31:00").decision()).isEqualTo(Decision.WAIT);
	}

	@Test
	void nothingIsSaidWithoutKnowingWhereTheVehicleIs() {
		assertThat(of(run(IN_PROGRESS, ahead("07:30:00", true), null), "07:30:00").decision()).isEqualTo(Decision.WAIT);
		assertThat(of(run(IN_PROGRESS, ahead("07:30:00", false), true), "07:30:00").decision()).isEqualTo(Decision.WAIT);
		assertThat(of(run(READY_TO_DEPART, ahead("07:30:00", true), false), "07:30:00").decision())
			.as("only the plan")
			.isEqualTo(Decision.WAIT);
		assertThat(of(run(IN_PROGRESS, ahead("07:30:00", true), false), "07:30:00").decision())
			.as("the plan and the delay on the route")
			.isEqualTo(Decision.ARRIVING);
	}

	@Test
	void atTheStopByTheDriversWord() {
		StopProgress there = new StopProgress(1, ID, false, at("07:28:00"), null, null, false, at("07:33:00"));
		assertThat(of(run(READY_TO_DEPART, there, null), "07:28:10"))
			.isEqualTo(new ArrivalTime(Decision.HERE, at("07:28:00")));
	}

	@Test
	void whatHasPassedIsOver() {
		StopProgress gone = new StopProgress(1, ID, true, at("07:28:00"), at("07:31:00"), null, false, at("07:33:00"));
		assertThat(of(run(IN_PROGRESS, gone, false), "07:32:00").decision()).isEqualTo(Decision.SKIP);
	}

	@Test
	void whoWasJustAcceptedHasJustBeenTold() {
		Progress near = run(IN_PROGRESS, ahead("07:32:00", false), false);
		assertThat(of(near, Duration.ZERO, at("07:29:30"), "07:30:00").decision()).isEqualTo(Decision.SKIP);
		assertThat(of(near, Duration.ZERO, at("07:28:59"), "07:30:00").decision()).isEqualTo(Decision.ARRIVING);
		StopProgress there = new StopProgress(1, ID, false, at("07:32:00"), null, null, false, at("07:35:00"));
		assertThat(of(run(IN_PROGRESS, there, false), Duration.ZERO, at("07:30:00"), "07:32:10").decision())
			.isEqualTo(Decision.SKIP);
	}

	/** The stop is planned for 07:34, the block 4 minutes earlier. */
	@Test
	void aBlockComesBeforeItsStop() {
		Duration earlier = Duration.ofMinutes(4);
		Progress onTime = run(READY_TO_DEPART, ahead("07:34:00", false), false);
		assertThat(of(onTime, earlier, LONG_AGO, "07:26:59").decision()).isEqualTo(Decision.WAIT);
		assertThat(of(onTime, earlier, LONG_AGO, "07:27:00")).isEqualTo(new ArrivalTime(Decision.ARRIVING, PLAN));
		Progress late = run(READY_TO_DEPART, ahead("07:44:00", false), false);
		assertThat(of(late, earlier, LONG_AGO, "07:37:00")).isEqualTo(new ArrivalTime(Decision.ARRIVING, at("07:40:00")));
	}

}
