package com.condoride.api.booking.application;

import java.time.Duration;
import java.util.List;
import java.util.UUID;

import com.condoride.api.IntegrationTest;
import com.condoride.api.StaffTokens;
import com.condoride.api.booking.application.BookingApi.Passenger;
import com.condoride.api.platform.security.AccessTokens;
import com.condoride.api.ride.application.PublishedRides.Published;
import com.condoride.api.settlement.application.CheckViews.Finding;
import com.condoride.api.settlement.application.FinanceChecks;
import org.jooq.DSLContext;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.test.web.servlet.MockMvc;

import static com.condoride.api.booking.application.BookingApi.read;
import static com.condoride.api.booking.application.OnTheWay.board;
import static com.condoride.api.booking.application.OnTheWay.driver;
import static com.condoride.api.booking.application.OnTheWay.paid;
import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** Rewards from the driver's "complete" to the next trip without commission, with the real events in between (AC-16). */
@IntegrationTest
class RewardedTripTests {

	@Autowired
	MockMvc mvc;

	@Autowired
	DSLContext db;

	@Autowired
	AccessTokens tokens;

	@Autowired
	FinanceChecks checks;

	private BookingApi api;

	private OnTheWay way;

	private UUID staff;

	@BeforeEach
	void setUp() {
		api = new BookingApi(mvc, db, tokens);
		way = new OnTheWay(api, null);
		staff = new StaffTokens(db, tokens).staff("FINANCE_OFFICER").id();
	}

	@AfterEach
	void end() {
		db.execute("UPDATE reward.programmes SET status = 'ENDED', ended_at = now() WHERE status <> 'ENDED'");
	}

	/** A programme that runs. */
	private void programme(String kind, String columns, String values) {
		db.execute("INSERT INTO reward.programmes (id, kind, name_en, name_am, status, starts_on, budget_minor, created_by, "
				+ "created_at, approved_by, activated_at, " + columns + ") VALUES (gen_random_uuid(), ?, 'First trip', 'የመጀመሪያ', "
				+ "'ACTIVE', current_date - 1, 1000000, ?, now(), ?, now() - interval '1 hour', " + values + ")", kind, staff,
				staff);
	}

	private UUID finished(Published ride, Passenger passenger, long waived, long owed) throws Exception {
		UUID booking = api.booked(passenger, ride, 0, 4, 1);
		String pin = read(api.view(passenger, booking), "$.boarding.pin");
		way.shouldHaveLeft(ride, Duration.ofMinutes(5));
		db.execute("UPDATE ride.rides SET status = 'IN_PROGRESS', started_at = departure_at WHERE id = ?", ride.id());
		assertThat(way.results(ride, board(booking, "PIN", pin), paid(booking, way.payable(booking))))
			.containsOnly("APPLIED");
		way.complete(ride)
			.andExpect(status().isOk())
			.andExpect(jsonPath("$.commissionStatus.waived.amountMinor").value(waived))
			.andExpect(jsonPath("$.commissionStatus.owedForThisRide.amountMinor").value(owed));
		return booking;
	}

	private void eventually(String sql, UUID id) throws InterruptedException {
		for (int i = 0; i < 200; i++) {
			if (db.resultQuery("SELECT count(*) " + sql, id).fetchOne(0, Integer.class) > 0) {
				return;
			}
			Thread.sleep(50);
		}
		throw new AssertionError("Nothing came: " + sql);
	}

	@Test
	void aTripEarnsAFreeJourneyAndCreditAndTheNextCostsNoCommission() throws Exception {
		// The first run repairs what other tests left behind; from then on the findings only change with what happens here.
		checks.run();
		List<Finding> before = checks.run().lastRun().findings();
		programme("COMMISSION_FREE_JOURNEY",
				"metric, threshold, period, min_riders, free_journeys, max_amount_minor, valid_days",
				"'COMPLETED_RIDES', 1, 'WHOLE', 1, 1, 100000, 30");
		programme("CASHBACK", "percent, max_amount_minor", "10, 5000");
		Published ride = way.today(3);
		Passenger passenger = api.passenger();
		Published next = api.rides.another(ride, ride.departureAt().plus(Duration.ofHours(3)), 3);
		// The commission of this seat, from its price.
		UUID probe = api.booked(api.passenger(), next, 0, 4, 1);
		long commission = db.resultQuery("SELECT commission_minor FROM booking.bookings WHERE id = ?", probe)
			.fetchOne(0, Long.class);
		assertThat(commission).isPositive();
		db.execute("DELETE FROM booking.booking_segment_allocations WHERE booking_id = ?", probe);
		db.execute("UPDATE booking.bookings SET status = 'CANCELLED', cancelled_at = now(), cancelled_by_type = 'SYSTEM' "
				+ "WHERE id = ?", probe);

		finished(ride, passenger, 0, commission);
		eventually("FROM reward.driver_awards WHERE driver_id = ?", ride.driverId());
		eventually("FROM reward.credits WHERE user_id = ?", passenger.id());
		finished(next, passenger, commission, 0);

		api.send(driver(ride), get("/v1/driver/wallet"), "")
			.andExpect(jsonPath("$.commissionOwed.amountMinor").value(commission))
			.andExpect(jsonPath("$.cashEligibility.unsettledRides").value(1));
		api.send(driver(ride), get("/v1/driver/rewards"), "")
			.andExpect(jsonPath("$.freeJourneys.length()").value(0))
			.andExpect(jsonPath("$.awards[0].status").value("USED"));
		// Nothing is missing for the ride that owes nothing.
		assertThat(checks.run().lastRun().findings()).isEqualTo(before);
	}

}
