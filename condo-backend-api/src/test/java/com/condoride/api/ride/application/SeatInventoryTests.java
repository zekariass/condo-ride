package com.condoride.api.ride.application;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.Callable;
import java.util.concurrent.ThreadLocalRandom;
import java.util.concurrent.atomic.AtomicIntegerArray;

import com.condoride.api.IntegrationTest;
import com.condoride.api.platform.security.AccessTokens;
import com.condoride.api.platform.web.problem.ApiException;
import com.condoride.api.platform.web.problem.ErrorCode;
import com.condoride.api.ride.application.RideFixtures.Driver;
import com.condoride.api.ride.application.RideFixtures.Route;
import com.condoride.api.ride.application.Rides.Segment;
import com.jayway.jsonpath.JsonPath;
import org.jooq.DSLContext;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.RepeatedTest;
import org.junit.jupiter.api.Test;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.transaction.IllegalTransactionStateException;
import org.springframework.transaction.support.TransactionTemplate;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** The seat primitives of {@link Rides} (technical design §10): no overbooking, no lost release, seats reused. */
@IntegrationTest
class SeatInventoryTests {

	@Autowired
	MockMvc mvc;

	@Autowired
	DSLContext db;

	@Autowired
	AccessTokens tokens;

	@Autowired
	Rides rides;

	@Autowired
	TransactionTemplate tx;

	private UUID ride;

	/** 4 seats, 5 stops (0-4), 4 segments (0-3). */
	@BeforeEach
	void publish() throws Exception {
		RideFixtures fixtures = new RideFixtures(mvc, db, tokens);
		Driver driver = fixtures.driver();
		Route route = fixtures.route();
		ride = UUID.fromString(JsonPath.read(RideFixtures.body(fixtures
			.as(driver, post("/v1/driver/rides"), RideFixtures.ride(driver, route, RideFixtures.morning(2), 4))
			.andExpect(status().isCreated())), "$.id"));
	}

	@Test
	void seatsAreTakenOnExactlyTheTravelledSegments() {
		assertThat(reserve(1, 3, 2)).isEqualTo(List.of(1, 2));
		assertThat(reserved()).containsExactly(0, 2, 2, 0);
		tx.executeWithoutResult(status -> rides.release(ride, 1, 3, 2));
		assertThat(reserved()).containsExactly(0, 0, 0, 0);
	}

	@Test
	void theSameSeatsServeOnePartyAfterAnother() {
		assertThat(reserve(0, 2, 4)).isNotNull();
		assertThat(reserve(2, 4, 4)).isNotNull();
		assertThat(reserved()).containsExactly(4, 4, 4, 4);
		assertThat(reserve(1, 2, 1)).isNull();
	}

	@Test
	void aSectionThatIsPartlyFullTakesNothing() {
		reserve(2, 3, 4);
		assertThat(reserve(0, 4, 1)).isNull();
		assertThat(reserved()).containsExactly(0, 0, 4, 0);
	}

	@Test
	void releasingMoreThanReservedIsRefusedAndChangesNothing() {
		reserve(0, 2, 1);
		assertThatThrownBy(() -> tx.executeWithoutResult(status -> rides.release(ride, 0, 3, 1)))
			.isInstanceOf(IllegalStateException.class);
		assertThat(reserved()).containsExactly(1, 1, 0, 0);
	}

	@Test
	void wrongSectionsAndMissingTransactionsAreRefused() {
		assertThatThrownBy(() -> tx.execute(status -> rides.reserve(ride, 2, 2, 1)))
			.isInstanceOf(IllegalArgumentException.class);
		assertThatThrownBy(() -> tx.execute(status -> rides.reserve(ride, 3, 5, 1)))
			.isInstanceOf(IllegalArgumentException.class);
		assertThatThrownBy(() -> tx.execute(status -> rides.reserve(ride, 0, 1, 0)))
			.isInstanceOf(IllegalArgumentException.class);
		assertThatThrownBy(() -> tx.execute(status -> rides.reserve(UUID.randomUUID(), 0, 1, 1)))
			.isInstanceOf(IllegalArgumentException.class);
		assertThatThrownBy(() -> rides.reserve(ride, 0, 1, 1)).isInstanceOf(IllegalTransactionStateException.class);
		assertThatThrownBy(() -> rides.release(ride, 0, 1, 1)).isInstanceOf(IllegalTransactionStateException.class);
		assertThatThrownBy(() -> rides.lock(ride)).isInstanceOf(IllegalTransactionStateException.class);
		assertThat(reserved()).containsExactly(0, 0, 0, 0);
	}

	@Test
	void manyPassengersWantTheLastSeatsOfOverlappingSections() throws Exception {
		// Every section crosses segment 1, so at most 4 of the 40 can win, and exactly 4 do.
		int[][] sections = { { 0, 2 }, { 1, 3 }, { 1, 2 }, { 0, 4 } };
		List<Callable<Boolean>> passengers = new ArrayList<>();
		for (int i = 0; i < 40; i++) {
			int[] section = sections[i % sections.length];
			passengers.add(() -> reserve(section[0], section[1], 1) != null);
		}
		assertThat(RideFixtures.together(passengers).stream().filter(won -> won)).hasSize(4);
		assertThat(reserved()[1]).isEqualTo(4);
	}

	@Test
	void passengersOnSeparateSectionsAllGetTheSameSeats() throws Exception {
		List<Callable<Boolean>> passengers = new ArrayList<>();
		for (int i = 0; i < 16; i++) {
			int from = i % 4;
			passengers.add(() -> reserve(from, from + 1, 1) != null);
		}
		assertThat(RideFixtures.together(passengers)).containsOnly(true);
		assertThat(reserved()).containsExactly(4, 4, 4, 4);
	}

	/** Without the ride lock, so that the segment locks alone have to hold. */
	@RepeatedTest(3)
	void bookingsAndCancellationsAtTheSameTimeLeaveTheRightCount() throws Exception {
		AtomicIntegerArray expected = new AtomicIntegerArray(4);
		List<Callable<Boolean>> passengers = new ArrayList<>();
		for (int i = 0; i < 24; i++) {
			passengers.add(() -> {
				for (int round = 0; round < 10; round++) {
					int from = ThreadLocalRandom.current().nextInt(4);
					int to = ThreadLocalRandom.current().nextInt(from + 1, 5);
					int seats = ThreadLocalRandom.current().nextInt(1, 3);
					if (reserve(from, to, seats) == null) {
						continue;
					}
					if (round % 3 == 0) {
						for (int segment = from; segment < to; segment++) {
							expected.addAndGet(segment, seats);
						}
					}
					else {
						tx.executeWithoutResult(status -> rides.release(ride, from, to, seats));
					}
				}
				return true;
			});
		}
		RideFixtures.together(passengers);
		int[] reserved = reserved();
		for (int segment = 0; segment < 4; segment++) {
			assertThat(reserved[segment]).isEqualTo(expected.get(segment)).isBetween(0, 4);
		}
	}

	@Test
	void aRolledBackBookingLeavesNothingBehind() {
		tx.executeWithoutResult(status -> {
			rides.lock(ride);
			rides.reserve(ride, 0, 4, 3);
			status.setRollbackOnly();
		});
		assertThat(reserved()).containsExactly(0, 0, 0, 0);
	}

	/** @return the segments taken, or {@code null} when there were not enough seats */
	private List<Integer> reserve(int from, int to, int seats) {
		try {
			return tx.execute(status -> rides.reserve(ride, from, to, seats));
		}
		catch (ApiException ex) {
			assertThat(ex.code()).isEqualTo(ErrorCode.SEATS_UNAVAILABLE);
			return null;
		}
	}

	private int[] reserved() {
		return rides.find(ride).orElseThrow().segments().stream().mapToInt(Segment::seatsReserved).toArray();
	}

}
