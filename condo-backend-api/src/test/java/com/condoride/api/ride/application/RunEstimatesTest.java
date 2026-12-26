package com.condoride.api.ride.application;

import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

import com.condoride.api.platform.persistence.Geo;
import com.condoride.api.platform.ratelimit.RateLimiter.Limit;
import com.condoride.api.ride.application.RideRuns.StopProgress;
import com.condoride.jooq.ride.tables.records.RidePositionsRecord;
import com.condoride.jooq.ride.tables.records.RideStopsRecord;
import com.condoride.jooq.ride.tables.records.RidesRecord;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

/** Passed stops, arrival times and waiting times (technical design §15). 4 stops, 3 km and 10 minutes apart. */
class RunEstimatesTest {

	private static final Instant DEPARTURE = Instant.parse("2026-12-28T04:00:00Z");

	private static final Limit ANY = new Limit(1, Duration.ofMinutes(1));

	static final RideRunProperties RUN = new RideRunProperties(Duration.ofMinutes(60), Duration.ofMinutes(15),
			Duration.ofMinutes(10), Duration.ofMinutes(60), Duration.ofMinutes(10), Duration.ofHours(3),
			Map.of("CAR", Duration.ofMinutes(3), "MINIBUS", Duration.ofMinutes(5)), Duration.ofMinutes(3),
			Duration.ofHours(24), Duration.ofMinutes(2), 100, Duration.ofSeconds(30), Duration.ofDays(90),
			Duration.ofHours(2), 200, 100, 40, Duration.ofSeconds(30), Duration.ofSeconds(60), Duration.ofMinutes(10),
			Duration.ofMinutes(5), ANY, ANY);

	private final RidesRecord ride = new RidesRecord().setId(UUID.randomUUID()).setVehicleCategoryCode("CAR");

	private final List<RideStopsRecord> stops = new ArrayList<>();

	private Set<Integer> served = Set.of(0, 1, 2, 3);

	private Duration wait = Duration.ofMinutes(3);

	private RidePositionsRecord position;

	@BeforeEach
	void plan() {
		for (int i = 0; i < 4; i++) {
			Instant at = DEPARTURE.plusSeconds(i * 600L);
			stops.add(new RideStopsRecord().setRideId(ride.getId())
				.setSeq((short) i)
				.setPlaceId(UUID.randomUUID())
				.setOffsetM(i * 3000)
				.setPlannedArrivalAt(at)
				.setPlannedDepartureAt(at));
		}
	}

	@Test
	void drivingTimesPlusAMinutePerServedStopInBetween() {
		start(DEPARTURE);
		Instant seen = DEPARTURE.plusSeconds(120);
		seenAt(seen, 500, false, 1, 300, 2, 700, 3, 1300);
		List<StopProgress> progress = at(seen.plusSeconds(10));
		assertThat(progress.get(0).passed()).isTrue();
		assertThat(progress.get(0).eta()).isNull();
		assertThat(progress.get(1).eta()).isEqualTo(seen.plusSeconds(300));
		assertThat(progress.get(2).eta()).isEqualTo(seen.plusSeconds(700 + 60));
		assertThat(progress.get(3).eta()).isEqualTo(seen.plusSeconds(1300 + 120));
		assertThat(progress).filteredOn(stop -> !stop.passed()).noneMatch(StopProgress::approximate);

		served = Set.of(0, 3);
		assertThat(at(seen.plusSeconds(10)).get(3).eta()).isEqualTo(seen.plusSeconds(1300));
	}

	@Test
	void straightLinesAreLabelled() {
		start(DEPARTURE);
		seenAt(DEPARTURE.plusSeconds(60), 500, true, 1, 300, 2, 700, 3, 1300);
		assertThat(at(DEPARTURE.plusSeconds(60)).get(1).approximate()).isTrue();
	}

	@Test
	void anArrivalTimeIsNeverInThePast() {
		start(DEPARTURE);
		seenAt(DEPARTURE.plusSeconds(60), 2900, false, 1, 5, 2, 700, 3, 1300);
		Instant now = DEPARTURE.plusSeconds(110);
		assertThat(at(now).get(1).eta()).isEqualTo(now);
	}

	@Test
	void withoutAFreshPositionThePlanIsShiftedByTheKnownDelay() {
		start(DEPARTURE.plusSeconds(300));
		assertThat(at(DEPARTURE.plusSeconds(330)).get(2).eta()).isEqualTo(DEPARTURE.plusSeconds(1200 + 300));

		// Seen half way to stop 1 at 04:09, planned for 04:05; then silence for 90 seconds.
		seenAt(DEPARTURE.plusSeconds(540), 1500, false, 1, 300, 2, 700, 3, 1300);
		StopProgress stop = at(DEPARTURE.plusSeconds(630)).get(2);
		assertThat(stop.eta()).isEqualTo(DEPARTURE.plusSeconds(1200 + 240));
		assertThat(stop.approximate()).isTrue();

		// The driver reports the arrival at stop 1 two minutes late.
		stops.get(1).setArrivedAt(DEPARTURE.plusSeconds(720));
		assertThat(at(DEPARTURE.plusSeconds(730)).get(2).eta()).isEqualTo(DEPARTURE.plusSeconds(1200 + 120));
	}

	@Test
	void beforeTheStartLaterStopsCountFromThePlannedDeparture() {
		ride.setStatus(RideStatus.READY_TO_DEPART.name());
		Instant seen = DEPARTURE.minusSeconds(600);
		seenAt(seen, 0, false, 0, 120, 1, 600, 2, 1000, 3, 1600);
		List<StopProgress> early = at(seen);
		assertThat(early.get(0).eta()).isEqualTo(seen.plusSeconds(120));
		assertThat(early.get(1).eta()).isEqualTo(DEPARTURE.plusSeconds(480));
		assertThat(early.get(2).eta()).isEqualTo(DEPARTURE.plusSeconds(880 + 60));

		// Ten minutes away at the departure time: everything moves.
		seenAt(DEPARTURE, 0, false, 0, 600, 1, 1080, 2, 1480, 3, 2080);
		List<StopProgress> late = at(DEPARTURE);
		assertThat(late.get(0).eta()).isEqualTo(DEPARTURE.plusSeconds(600));
		assertThat(late.get(1).eta()).isEqualTo(DEPARTURE.plusSeconds(600 + 60 + 480));
	}

	@Test
	void beforeTheStartThePositionPassesNothing() {
		ride.setStatus(RideStatus.READY_TO_DEPART.name());
		seenAt(DEPARTURE, 5000, false);
		assertThat(at(DEPARTURE)).noneMatch(StopProgress::passed);
	}

	@Test
	void aStopIsPassedMoreThanAHundredMetresBeyondIt() {
		start(DEPARTURE);
		seenAt(DEPARTURE.plusSeconds(600), 3100, false);
		assertThat(at(DEPARTURE.plusSeconds(600)).get(1).passed()).isFalse();
		seenAt(DEPARTURE.plusSeconds(600), 3101, false);
		assertThat(at(DEPARTURE.plusSeconds(600)).get(1).passed()).isTrue();
	}

	@Test
	void aStopBeforeTheOneTheVehicleStandsAtIsPassed() {
		start(DEPARTURE);
		stops.get(2).setArrivedAt(DEPARTURE.plusSeconds(1200));
		List<StopProgress> progress = at(DEPARTURE.plusSeconds(1210));
		assertThat(progress.get(1).passed()).isTrue();
		assertThat(progress.get(2).passed()).isFalse();
		assertThat(progress.get(2).eta()).isNull();
	}

	@Test
	void theDriverWaitsFromTheArrivalButNeverLessThanFromThePlan() {
		start(DEPARTURE);
		assertThat(at(DEPARTURE).get(1).waitsUntil()).isNull();
		stops.get(1).setArrivedAt(DEPARTURE.plusSeconds(300));
		assertThat(at(DEPARTURE.plusSeconds(310)).get(1).waitsUntil()).isEqualTo(DEPARTURE.plusSeconds(600 + 180));
		stops.get(1).setArrivedAt(DEPARTURE.plusSeconds(700));
		assertThat(at(DEPARTURE.plusSeconds(710)).get(1).waitsUntil()).isEqualTo(DEPARTURE.plusSeconds(700 + 180));
		wait = Duration.ofMinutes(5);
		assertThat(at(DEPARTURE.plusSeconds(710)).get(1).waitsUntil()).isEqualTo(DEPARTURE.plusSeconds(700 + 300));
	}

	private void start(Instant at) {
		ride.setStatus(RideStatus.IN_PROGRESS.name()).setStartedAt(at);
		stops.getFirst().setArrivedAt(at).setDepartedAt(at);
	}

	/** @param legs stop and driving seconds, in pairs */
	private void seenAt(Instant at, int offsetM, boolean approximate, Integer... legs) {
		Integer[] seqs = new Integer[legs.length / 2];
		Integer[] seconds = new Integer[seqs.length];
		for (int i = 0; i < seqs.length; i++) {
			seqs[i] = legs[2 * i];
			seconds[i] = legs[2 * i + 1];
		}
		position = new RidePositionsRecord().setRideId(ride.getId())
			.setRecordedAt(at)
			.setLocation(Geo.point(9.01, 38.7))
			.setOffsetM(offsetM)
			.setOffsetAt(at)
			.setLegsFrom(at)
			.setLegsStopSeqs(seqs)
			.setLegsDriveS(seconds)
			.setLegsApproximate(approximate);
	}

	private List<StopProgress> at(Instant now) {
		return new RunEstimates(ride, stops, served, 0, position, RUN, wait,
				new EnRouteProperties(Duration.ofSeconds(180), Duration.ofSeconds(60)), now)
			.progress()
			.stops();
	}

}
