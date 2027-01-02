package com.condoride.api.booking.application;

import java.time.Duration;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.Callable;
import java.util.concurrent.ThreadLocalRandom;

import com.condoride.api.IntegrationTest;
import com.condoride.api.booking.application.BookingApi.Passenger;
import com.condoride.api.platform.security.AccessTokens;
import com.condoride.api.ride.application.PublishedRides.Published;
import org.jooq.DSLContext;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.RepeatedTest;
import org.junit.jupiter.api.Test;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.test.web.servlet.MockMvc;

import static com.condoride.api.booking.application.BookingApi.await;
import static com.condoride.api.booking.application.BookingApi.outcome;
import static com.condoride.api.booking.application.BookingApi.together;
import static com.condoride.api.ride.application.PublishedRides.morning;
import static org.assertj.core.api.Assertions.assertThat;

/**
 * Many people at the same moment (AC-04), over HTTP with real threads against the real database. {@link BookingApi#seats}
 * checks after every race that the seat counters are exactly the seats of the active bookings and allocations.
 */
@IntegrationTest
class BookingRaceTests {

	@Autowired
	MockMvc mvc;

	@Autowired
	DSLContext db;

	@Autowired
	AccessTokens tokens;

	@Autowired
	HoldExpiry expiry;

	private BookingApi api;

	@BeforeEach
	void setUp() {
		api = new BookingApi(mvc, db, tokens);
	}

	/** Quotes first, so that only the bookings race. */
	private Callable<String> booking(Published ride, int from, int to, int seats) throws Exception {
		Passenger passenger = api.passenger();
		String quoteId = api.quoted(passenger, ride, from, to, seats);
		return () -> outcome(api.book(passenger, quoteId));
	}

	@Test
	void theLastSeatsOfOverlappingSectionsAreSoldExactlyOnce() throws Exception {
		Published ride = api.rides.publish(morning(2), 4);
		api.booked(api.passenger(), ride, 0, 4, 1);
		// All cross segment 1, where 3 seats are left.
		int[][] sections = { { 0, 2 }, { 1, 3 }, { 1, 2 }, { 0, 4 } };
		List<Callable<String>> passengers = new ArrayList<>();
		for (int i = 0; i < 32; i++) {
			passengers.add(booking(ride, sections[i % 4][0], sections[i % 4][1], 1));
		}
		List<String> outcomes = together(passengers);
		assertThat(outcomes).containsOnly("201", "409 SEATS_UNAVAILABLE");
		assertThat(Collections.frequency(outcomes, "201")).isEqualTo(3);
		assertThat(api.seats(ride).get(1)).isEqualTo(4);
	}

	@Test
	void separateSectionsShareTheSameSeat() throws Exception {
		Published ride = api.rides.publish(morning(2), 1);
		List<Callable<String>> passengers = new ArrayList<>();
		for (int from = 0; from < 4; from++) {
			passengers.add(booking(ride, from, from + 1, 1));
		}
		assertThat(together(passengers)).containsOnly("201");
		assertThat(api.seats(ride)).containsExactly(1, 1, 1, 1);
	}

	@RepeatedTest(3)
	void cancellingTwiceAtOnceReleasesOnce() throws Exception {
		Published ride = api.rides.publish(morning(2), 4);
		// Keeps seats reserved, so that a second release would succeed and be noticed.
		api.booked(api.passenger(), ride, 0, 4, 2);
		Passenger passenger = api.passenger();
		UUID id = api.booked(passenger, ride, 0, 4, 1);
		String token = api.token(passenger, id);
		Callable<String> cancel = () -> outcome(api.cancel(passenger, id, token));
		assertThat(together(Collections.nCopies(6, cancel))).containsOnlyOnce("200").contains("409 INVALID_STATE")
			.containsOnly("200", "409 INVALID_STATE");
		assertThat(api.seats(ride)).containsExactly(2, 2, 2, 2);
		assertThat(api.history(id)).hasSize(2);
	}

	@RepeatedTest(5)
	void aRideCancelledWhilePeopleBookKeepsNoActiveBooking() throws Exception {
		Published ride = api.rides.publish(morning(2), 4);
		UUID before = api.booked(api.passenger(), ride, 0, 4, 1);
		List<Callable<String>> tasks = new ArrayList<>();
		for (int i = 0; i < 12; i++) {
			tasks.add(booking(ride, i % 4, i % 4 + 1, 1));
		}
		// A little later each time, so that some bookings come before it and some after.
		tasks.add(6, () -> {
			Thread.sleep(ThreadLocalRandom.current().nextInt(25));
			return outcome(api.rides.cancel(ride));
		});
		List<String> outcomes = together(tasks);
		assertThat(outcomes.get(6)).isEqualTo("200");
		assertThat(outcomes).isSubsetOf("200", "201", "409 RIDE_NOT_BOOKABLE", "409 SEATS_UNAVAILABLE");
		await(() -> !"CONFIRMED".equals(api.storedStatus(before)));
		assertThat(db.resultQuery("SELECT DISTINCT status FROM booking.bookings WHERE ride_id = ?", ride.id())
			.fetch(0, String.class)).containsExactly("CANCELLED");
		assertThat(api.seats(ride)).containsExactly(0, 0, 0, 0);
	}

	@RepeatedTest(5)
	void onePassengerCannotBookTwoOverlappingRidesAtOnce() throws Exception {
		Passenger passenger = api.passenger();
		List<Published> rides = new ArrayList<>();
		List<Callable<String>> tasks = new ArrayList<>();
		for (int i = 0; i < 4; i++) {
			Published ride = api.rides.publish(morning(2), 2);
			String quoteId = api.quoted(passenger, ride, 0, 4, 1);
			rides.add(ride);
			tasks.add(() -> outcome(api.book(passenger, quoteId)));
		}
		assertThat(together(tasks)).containsOnlyOnce("201").containsOnly("201", "409 OVERLAPPING_BOOKING");
		assertThat(rides.stream().mapToInt(ride -> api.seats(ride).getFirst()).sum()).isEqualTo(1);
	}

	@RepeatedTest(3)
	void onePassengerCannotBookARideTwiceAtOnce() throws Exception {
		Published ride = api.rides.publish(morning(2), 4);
		Passenger passenger = api.passenger();
		String quoteId = api.quoted(passenger, ride, 0, 2, 1);
		String other = api.quoted(passenger, ride, 2, 4, 1);
		List<Callable<String>> tasks = new ArrayList<>();
		for (int i = 0; i < 6; i++) {
			String quote = i % 2 == 0 ? quoteId : other;
			tasks.add(() -> outcome(api.book(passenger, quote)));
		}
		assertThat(together(tasks)).containsOnlyOnce("201").containsOnly("201", "409 DUPLICATE_ACTIVE_BOOKING");
		assertThat(api.seats(ride).stream().mapToInt(seats -> seats).sum()).isEqualTo(2);
	}

	@Test
	void theSameKeySentTwiceAtOnceBooksOnce() throws Exception {
		Published ride = api.rides.publish(morning(2), 4);
		Passenger passenger = api.passenger();
		String quoteId = api.quoted(passenger, ride, 0, 4, 1);
		String key = UUID.randomUUID().toString();
		Callable<String> book = () -> outcome(api.book(passenger, quoteId, key));
		assertThat(together(Collections.nCopies(5, book))).contains("201").isSubsetOf("201", "409 REQUEST_IN_PROGRESS");
		assertThat(outcome(api.book(passenger, quoteId, key))).isEqualTo("201");
		assertThat(api.seats(ride)).containsExactly(1, 1, 1, 1);
	}

	/** Three ways to end one booking meet: whichever comes first, the seats come back once. */
	@RepeatedTest(5)
	void cancellationExpiryAndTheRidesCancellationReleaseOnce() throws Exception {
		Published ride = api.rides.publish(morning(2), 4);
		Passenger passenger = api.passenger();
		UUID held = api.booked(passenger, ride, 0, 3, 2);
		api.hold(held, Duration.ofSeconds(-61));
		UUID other = api.booked(api.passenger(), ride, 0, 4, 1);
		String token = api.token(passenger, held);
		List<Callable<String>> tasks = List.of(() -> outcome(api.cancel(passenger, held, token)),
				() -> outcome(api.rides.cancel(ride)), this::expire, this::expire);
		assertThat(together(tasks).getFirst()).isIn("200", "409 INVALID_STATE");
		await(() -> "CANCELLED".equals(api.storedStatus(other)));
		assertThat(api.storedStatus(held)).isIn("CANCELLED", "EXPIRED");
		assertThat(api.history(held)).hasSize(2);
		assertThat(api.seats(ride)).containsExactly(0, 0, 0, 0);
	}

	private String expire() {
		expiry.run(BookingStatus.HELD);
		return "ran";
	}

	/** Bookings and cancellations of any section and size, all mixed, on two rides that the same people use. */
	@Test
	void aBusyRideKeepsItsBooks() throws Exception {
		List<Published> rides = List.of(api.rides.publish(morning(2), 4), api.rides.publish(morning(3), 3));
		List<Callable<Integer>> people = new ArrayList<>();
		for (int i = 0; i < 16; i++) {
			Passenger passenger = api.passenger();
			people.add(() -> {
				int booked = 0;
				for (int round = 0; round < 6; round++) {
					Published ride = rides.get(ThreadLocalRandom.current().nextInt(2));
					int from = ThreadLocalRandom.current().nextInt(4);
					int to = ThreadLocalRandom.current().nextInt(from + 1, 5);
					var quote = api.quote(passenger, ride, from, to, ThreadLocalRandom.current().nextInt(1, 3));
					if (!"201".equals(outcome(quote))) {
						assertThat(outcome(quote)).isIn("409 SEATS_UNAVAILABLE", "409 DUPLICATE_ACTIVE_BOOKING");
						continue;
					}
					var result = api.book(passenger, BookingApi.read(quote, "$.quoteId"));
					if (!"201".equals(outcome(result))) {
						assertThat(outcome(result)).isEqualTo("409 SEATS_UNAVAILABLE");
						continue;
					}
					booked++;
					if (round % 3 != 2) {
						UUID id = UUID.fromString(BookingApi.read(result, "$.id"));
						assertThat(outcome(api.cancel(passenger, id, api.token(passenger, id)))).isEqualTo("200");
					}
				}
				return booked;
			});
		}
		assertThat(together(people).stream().mapToInt(count -> count).sum()).isPositive();
		assertThat(api.seats(rides.get(0))).allMatch(seats -> seats >= 0 && seats <= 4);
		assertThat(api.seats(rides.get(1))).allMatch(seats -> seats >= 0 && seats <= 3);
	}

}
