package com.condoride.api.settlement.application;

import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.UUID;

import com.condoride.api.booking.application.RideSettlement;
import com.condoride.api.booking.application.RideSettlement.Carried;
import com.condoride.api.booking.application.RideSettlement.CompletedRide;
import com.condoride.api.booking.application.RideSettlement.Paid;
import com.condoride.api.booking.application.RideSettlement.Settled;
import com.condoride.api.platform.money.Money;
import com.condoride.api.platform.security.AccessTokens;
import com.condoride.api.ride.application.PublishedRides;
import com.condoride.api.ride.application.PublishedRides.Published;
import com.condoride.api.ride.application.RideFixtures;
import com.condoride.api.settlement.application.DriverAccounts.Decision;
import org.jooq.DSLContext;

import org.springframework.test.web.servlet.MockMvc;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * Drivers whose completed rides are settled straight away, with any amounts. The rides are copies of one published ride
 * and have no bookings; {@code CashLimitTests} goes the whole way.
 */
final class SettlementFixtures {

	private final DSLContext db;

	private final TransactionTemplate tx;

	private final RideSettlement settlement;

	private final RideFixtures fixtures;

	private final Published template;

	SettlementFixtures(MockMvc mvc, DSLContext db, AccessTokens tokens, TransactionTemplate tx,
			RideSettlement settlement) throws Exception {
		this.db = db;
		this.tx = tx;
		this.settlement = settlement;
		this.fixtures = new RideFixtures(mvc, db, tokens);
		this.template = new PublishedRides(mvc, db, tokens).publish(PublishedRides.morning(3), 4);
	}

	RideFixtures.Driver driver() {
		return fixtures.driver();
	}

	/** The checks look at every completed ride; other tests complete some that nobody settles. */
	void onlyRidesFromNowOn() {
		db.execute("UPDATE settlement.settled_since SET at = now()");
	}

	/** Completed, but not settled. */
	UUID ride(UUID driverId, Instant completedAt) {
		UUID id = UUID.randomUUID();
		db.execute("INSERT INTO ride.rides SELECT (jsonb_populate_record(r, jsonb_build_object('id', ?::text, 'driver_id', "
				+ "?::text, 'status', 'COMPLETED', 'started_at', ?::text, 'completed_at', ?::text))).* "
				+ "FROM ride.rides r WHERE id = ?", id.toString(), driverId.toString(),
				completedAt.minus(40, ChronoUnit.MINUTES).toString(), completedAt.toString(), template.id());
		RideFixtures.copyPath(db, template.id(), id);
		return id;
	}

	static CompletedRide completed(UUID ride, UUID driverId, Instant at, Carried... carried) {
		return new CompletedRide(ride, driverId, at, 4, List.of(carried));
	}

	static Carried carried(Paid paid, int seats, long fare, long commission) {
		return new Carried(UUID.randomUUID(), seats, paid, Money.etb(fare), Money.etb(0), Money.etb(commission));
	}

	Settled settle(CompletedRide ride) {
		return tx.execute(status -> settlement.settle(ride));
	}

	/** One cash passenger, now. @return the ride */
	UUID settled(UUID driverId, long commission) {
		Instant now = Instant.now().truncatedTo(ChronoUnit.MICROS);
		UUID ride = ride(driverId, now);
		settle(completed(ride, driverId, now, carried(Paid.CASH, 1, commission * 10, commission)));
		return ride;
	}

	UUID liability(UUID ride) {
		return db.resultQuery("SELECT id FROM settlement.commission_liabilities WHERE ride_id = ?", ride)
			.fetchOne(0, UUID.class);
	}

	/** {@code SETTLED 0}: status and what is outstanding. */
	String liabilityOf(UUID ride) {
		return db.resultQuery("SELECT status || ' ' || outstanding_minor FROM settlement.commission_liabilities "
				+ "WHERE ride_id = ?", ride).fetchOne(0, String.class);
	}

	/** Rides, amount and whether cash is allowed, as stored. */
	String position(UUID driverId) {
		return db.resultQuery("SELECT unsettled_rides_count || ' ' || outstanding_minor || ' ' "
				+ "|| coalesce(restriction_reason, 'OK') FROM settlement.driver_cash_positions WHERE driver_id = ?", driverId)
			.fetchOne(0, String.class);
	}

	List<String> history(UUID driverId) {
		return db.resultQuery("SELECT reason || ' ' || cash_eligible || ' ' || actor_type "
				+ "FROM settlement.driver_cash_eligibility_history WHERE driver_id = ? ORDER BY at, id", driverId)
			.fetch(0, String.class);
	}

	List<String> journals(UUID about) {
		return db.resultQuery("SELECT journal_type FROM ledger.ledger_journals WHERE business_ref_id = ? "
				+ "ORDER BY posted_at, id", about).fetch(0, String.class);
	}

	static Decision decision() {
		return new Decision(UUID.randomUUID(), UUID.randomUUID(), UUID.randomUUID(), "Agreed with finance");
	}

}
