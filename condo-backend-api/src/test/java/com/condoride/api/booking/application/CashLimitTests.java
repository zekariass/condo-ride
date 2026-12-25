package com.condoride.api.booking.application;

import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.Callable;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;

import com.condoride.api.IntegrationTest;
import com.condoride.api.booking.application.BookingApi.Passenger;
import com.condoride.api.platform.money.Money;
import com.condoride.api.platform.security.AccessTokens;
import com.condoride.api.ride.application.PublishedRides.Published;
import com.condoride.api.settlement.application.CheckViews.Check;
import com.condoride.api.settlement.application.DriverAccounts;
import com.condoride.api.settlement.application.DriverAccounts.Decision;
import com.condoride.api.settlement.application.DriverAccounts.Limits;
import com.condoride.api.settlement.application.FinanceChecks;
import org.jooq.DSLContext;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.transaction.support.TransactionTemplate;

import static com.condoride.api.booking.application.BookingApi.outcome;
import static com.condoride.api.booking.application.BookingApi.read;
import static com.condoride.api.booking.application.BookingApi.refused;
import static com.condoride.api.booking.application.BookingApi.together;
import static com.condoride.api.booking.application.OnTheWay.board;
import static com.condoride.api.booking.application.OnTheWay.driver;
import static com.condoride.api.booking.application.OnTheWay.paid;
import static com.condoride.api.ride.application.PublishedRides.morning;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatExceptionOfType;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * From a cash ride to the commission it costs and the bookings that stops (AC-12, AC-14), over HTTP with the real
 * settlement.
 */
@IntegrationTest
class CashLimitTests {

	@Autowired
	MockMvc mvc;

	@Autowired
	DSLContext db;

	@Autowired
	AccessTokens tokens;

	@Autowired
	TransactionTemplate tx;

	@Autowired
	DriverAccounts accounts;

	@Autowired
	FinanceChecks checks;

	private BookingApi api;

	private OnTheWay way;

	@BeforeEach
	void setUp() {
		api = new BookingApi(mvc, db, tokens);
		way = new OnTheWay(api, null);
	}

	private static Decision decision() {
		return new Decision(UUID.randomUUID(), UUID.randomUUID(), UUID.randomUUID(), "Agreed");
	}

	private void act(Runnable change) {
		tx.executeWithoutResult(status -> change.run());
	}

	/** Cash ends with this many unpaid rides. */
	private void limit(Published ride, int rides) {
		act(() -> accounts.setLimits(decision(), ride.driverId(), new Limits(rides, Money.etb(1_000_000))));
	}

	/** Under way with passengers who are on board and have paid, except the last one. @return their bookings */
	private List<UUID> underWay(Published ride, int passengers, Duration ago) throws Exception {
		List<UUID> bookings = new ArrayList<>();
		List<String> events = new ArrayList<>();
		for (int i = 0; i < passengers; i++) {
			Passenger passenger = api.passenger();
			UUID booking = api.booked(passenger, ride, 0, 4, 1);
			bookings.add(booking);
			events.add(board(booking, "PIN", read(api.view(passenger, booking), "$.boarding.pin")));
			if (i < passengers - 1 || passengers == 1) {
				events.add(paid(booking, way.payable(booking)));
			}
			else {
				events.add(OnTheWay.event("CASH_NOT_COLLECTED", OnTheWay.about(booking)));
			}
		}
		way.shouldHaveLeft(ride, ago);
		db.execute("UPDATE ride.rides SET status = 'IN_PROGRESS', started_at = departure_at WHERE id = ?", ride.id());
		assertThat(way.results(ride, events.toArray(String[]::new))).containsOnly("APPLIED");
		return bookings;
	}

	private ResultActions wallet(Published ride) throws Exception {
		return api.send(driver(ride), get("/v1/driver/wallet"), "");
	}

	private long commission(UUID booking) {
		return db.resultQuery("SELECT commission_minor FROM booking.bookings WHERE id = ?", booking)
			.fetchOne(0, Long.class);
	}

	private long liabilities(Published ride) {
		return db.resultQuery("SELECT count(*) FROM settlement.commission_liabilities WHERE driver_id = ?",
				ride.driverId()).fetchOne(0, Long.class);
	}

	// ------------------------------------------------------------------------------------------------ one after the other

	@Test
	void completingACashRideCostsTheCommissionOfThoseWhoPaid() throws Exception {
		Published ride = way.today(3);
		List<UUID> bookings = underWay(ride, 3, Duration.ofMinutes(5));
		long owed = commission(bookings.get(0)) + commission(bookings.get(1));
		assertThat(owed).isPositive();
		way.complete(ride)
			.andExpect(status().isOk())
			.andExpect(jsonPath("$.earnings.commission.amountMinor").value(owed))
			.andExpect(jsonPath("$.commissionStatus.owedForThisRide.amountMinor").value(owed))
			.andExpect(jsonPath("$.commissionStatus.paidFromPrepaid.amountMinor").value(0))
			.andExpect(jsonPath("$.commissionStatus.totalOwed.amountMinor").value(owed))
			.andExpect(jsonPath("$.commissionStatus.cashEligibility.eligible").value(true))
			.andExpect(jsonPath("$.commissionStatus.cashEligibility.unsettledRides").value(1));
		wallet(ride).andExpect(status().isOk()).andExpect(jsonPath("$.commissionOwed.amountMinor").value(owed));
		assertThat(checks.run().lastRun().findings())
			.noneMatch(finding -> finding.check() == Check.RIDES_SETTLED);
	}

	@Test
	void theLimitStopsNewCashBookingsAndPayingAllowsThemAgain() throws Exception {
		Published ride = way.today(2);
		limit(ride, 1);
		Published tomorrow = api.rides.another(ride, morning(2), 4);
		Passenger early = api.passenger();
		UUID confirmed = api.booked(early, tomorrow, 0, 4, 1);
		Passenger late = api.passenger();
		String quoteId = api.quoted(late, tomorrow, 0, 4, 1);
		underWay(ride, 1, Duration.ofMinutes(5));
		way.complete(ride)
			.andExpect(jsonPath("$.commissionStatus.cashEligibility.eligible").value(false))
			.andExpect(jsonPath("$.commissionStatus.cashEligibility.reason").value("MAX_RIDES"));

		refused(api.book(late, quoteId), 409, "CASH_NOT_AVAILABLE");
		refused(api.quote(late, tomorrow, 0, 4, 1), 409, "CASH_NOT_AVAILABLE");
		assertThat(api.storedStatus(confirmed)).isEqualTo("CONFIRMED");
		// The driver can still offer rides.
		api.rides.another(ride, morning(3), 4);

		long owed = read(wallet(ride), "$.commissionOwed.amountMinor") instanceof Number amount ? amount.longValue() : 0;
		act(() -> accounts.settleManually(decision(), ride.driverId(), Money.etb(owed)));
		assertThat(outcome(api.book(late, quoteId))).isEqualTo("201");
	}

	// ------------------------------------------------------------------------------------------------ at the same moment

	/** Deterministic: the booking waits for the ride that is just being settled, and then sees it. */
	@Test
	void aBookingWaitsForTheRideThatReachesTheLimit() throws Exception {
		Published ride = way.today(2);
		limit(ride, 1);
		Published tomorrow = api.rides.another(ride, morning(2), 4);
		Passenger passenger = api.passenger();
		String quoteId = api.quoted(passenger, tomorrow, 0, 4, 1);
		underWay(ride, 1, Duration.ofMinutes(5));
		CountDownLatch settled = new CountDownLatch(1);
		CountDownLatch commit = new CountDownLatch(1);
		try (var threads = Executors.newFixedThreadPool(2)) {
			Future<?> completion = threads.submit(() -> tx.executeWithoutResult(status -> {
				try {
					way.complete(ride).andExpect(status().isOk());
					settled.countDown();
					commit.await();
				}
				catch (Exception ex) {
					throw new IllegalStateException(ex);
				}
			}));
			assertThat(settled.await(20, TimeUnit.SECONDS)).isTrue();
			Future<String> booking = threads.submit(() -> outcome(api.book(passenger, quoteId)));
			assertThatExceptionOfType(TimeoutException.class).isThrownBy(() -> booking.get(1, TimeUnit.SECONDS));
			commit.countDown();
			completion.get(20, TimeUnit.SECONDS);
			assertThat(booking.get(20, TimeUnit.SECONDS)).isEqualTo("409 CASH_NOT_AVAILABLE");
		}
		finally {
			commit.countDown();
		}
	}

	/** Two rides of one driver end while many passengers book the driver's other rides. */
	@Test
	void ridesEndWhileOthersBook() throws Exception {
		for (int round = 0; round < 5; round++) {
			Published first = way.today(2);
			limit(first, 2);
			Published second = api.rides.another(first, Instant.now().plus(Duration.ofHours(3)), 2);
			List<Published> later = List.of(api.rides.another(first, morning(2), 4),
					api.rides.another(first, morning(3), 4));
			List<Callable<String>> tasks = new ArrayList<>();
			for (int i = 0; i < 12; i++) {
				Published ride = later.get(i % 2);
				Passenger passenger = api.passenger();
				String quoteId = api.quoted(passenger, ride, 0, 4, 1);
				tasks.add(() -> outcome(api.book(passenger, quoteId)));
			}
			underWay(first, 2, Duration.ofMinutes(100));
			underWay(second, 2, Duration.ofMinutes(5));
			tasks.add(() -> outcome(way.complete(first)));
			tasks.add(() -> outcome(way.complete(second)));
			Collections.shuffle(tasks);

			List<String> outcomes = together(tasks);
			// Whichever of them come first.
			assertThat(outcomes).isSubsetOf("201", "200", "409 CASH_NOT_AVAILABLE", "409 SEATS_UNAVAILABLE");
			assertThat(Collections.frequency(outcomes, "200")).as("both rides ended").isEqualTo(2);
			later.forEach(api::seats);
			assertThat(liabilities(first)).isEqualTo(2);
			wallet(first).andExpect(jsonPath("$.cashEligibility.eligible").value(false))
				.andExpect(jsonPath("$.cashEligibility.unsettledRides").value(2));
			refused(api.quote(api.passenger(), later.get(0), 0, 4, 1), 409, "CASH_NOT_AVAILABLE");
		}
	}

	@Test
	void completingTwiceAtOnceSettlesOnce() throws Exception {
		Published ride = way.today(2);
		underWay(ride, 1, Duration.ofMinutes(5));
		List<Callable<String>> twice = Collections.nCopies(6, () -> outcome(way.complete(ride)));
		List<String> outcomes = together(twice);
		assertThat(outcomes).containsOnly("200", "409 INVALID_STATE");
		assertThat(Collections.frequency(outcomes, "200")).isEqualTo(1);
		assertThat(liabilities(ride)).isEqualTo(1);
	}

	/** A payment arrives while the ride it could pay ends: whatever comes first, nothing is lost. */
	@Test
	void payingWhileARideEnds() throws Exception {
		for (int round = 0; round < 5; round++) {
			Published ride = way.today(2);
			UUID booking = underWay(ride, 1, Duration.ofMinutes(5)).getFirst();
			assertThat(together(List.<Callable<String>>of(() -> outcome(way.complete(ride)), () -> {
				act(() -> accounts.settleManually(decision(), ride.driverId(), Money.etb(5_000)));
				return "paid";
			}))).containsExactly("200", "paid");
			wallet(ride).andExpect(jsonPath("$.commissionOwed.amountMinor").value(0))
				.andExpect(jsonPath("$.prepaidBalance.amountMinor").value(5_000 - commission(booking)));
		}
	}

}
