package com.condoride.api.booking.application;

import java.time.Duration;
import java.time.Instant;

import com.condoride.api.booking.application.LeaveTime.Decision;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

/** The plan is 07:30 and the way takes 15 minutes, the buffer included. */
class LeaveTimeTest {

	private static final Instant PLAN = at("07:30");

	private static final Instant LONG_AGO = PLAN.minus(Duration.ofDays(1));

	private static Instant at(String time) {
		return Instant.parse("2026-12-28T" + time + ":00Z");
	}

	private static LeaveTime of(String expected, Instant confirmedAt, Instant now) {
		return LeaveTime.of(PLAN, at(expected), Duration.ofMinutes(15), Duration.ofMinutes(10), confirmedAt, now);
	}

	private static Decision decision(String expected, String now) {
		return of(expected, LONG_AGO, at(now)).decision();
	}

	@Test
	void byThePlan() {
		assertThat(of("07:30", LONG_AGO, at("07:15").minusMillis(1)).decision()).isEqualTo(Decision.WAIT);
		assertThat(decision("07:30", "07:15")).isEqualTo(Decision.SEND);
		assertThat(decision("07:30", "07:25")).isEqualTo(Decision.SEND);
		assertThat(of("07:30", LONG_AGO, at("07:25").plusMillis(1)).decision()).isEqualTo(Decision.SKIP);
	}

	@Test
	void aLateVehicle() {
		assertThat(decision("08:00", "07:44")).isEqualTo(Decision.WAIT);
		assertThat(of("08:00", LONG_AGO, at("07:45")))
			.isEqualTo(new LeaveTime(at("08:00"), at("08:00"), Decision.SEND));
		assertThat(decision("08:00", "07:56")).isEqualTo(Decision.SKIP);
	}

	@Test
	void anEarlyVehicle() {
		assertThat(of("07:20", LONG_AGO, at("07:05"))).isEqualTo(new LeaveTime(at("07:20"), PLAN, Decision.SEND));
		assertThat(of("07:10", LONG_AGO, at("07:12"))).as("there already, and waits")
			.isEqualTo(new LeaveTime(PLAN, PLAN, Decision.SEND));
		assertThat(decision("07:10", "07:26")).isEqualTo(Decision.SKIP);
	}

	@Test
	void whoBookedLaterKnows() {
		assertThat(of("07:30", at("07:15"), at("07:16")).decision()).isEqualTo(Decision.SEND);
		assertThat(of("07:30", at("07:16"), at("07:17")).decision()).isEqualTo(Decision.SKIP);
		assertThat(of("08:00", at("07:20"), at("07:45")).decision()).as("before the time that counts now")
			.isEqualTo(Decision.SEND);
	}

	@Test
	void withoutAWalkItEndsWithThePickup() {
		assertThat(LeaveTime.of(PLAN, PLAN, Duration.ofMinutes(5), Duration.ofMinutes(10), LONG_AGO, PLAN).decision())
			.isEqualTo(Decision.SKIP);
	}

}
