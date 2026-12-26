package com.condoride.api.booking.application;

import java.time.Duration;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ThreadLocalRandom;

import com.condoride.api.notification.application.Notice;
import com.condoride.api.notification.application.Notifier;
import org.jooq.DSLContext;

/** What the tests of the reminders share. */
final class Reminders {

	private Reminders() {
	}

	/** The real one, except for the users the test lets fail, after the message has been stored. */
	static final class FailingNotifier implements Notifier {

		final Set<UUID> failing = ConcurrentHashMap.newKeySet();

		private final Notifier real;

		FailingNotifier(Notifier real) {
			this.real = real;
		}

		@Override
		public void send(Notice notice) {
			real.send(notice);
			if (failing.contains(notice.userId())) {
				throw new IllegalStateException("as the test wants it");
			}
		}

	}

	/** Moves the ride and its bookings, so that this one boards in this time by the plan. */
	static void boardsIn(DSLContext db, UUID bookingId, Duration in) {
		String by = "(SELECT now() + " + in.toSeconds() + " * interval '1 second' - pickup_at AS d, ride_id "
				+ "FROM booking.bookings WHERE id = '" + bookingId + "') m";
		db.execute("UPDATE ride.rides SET departure_at = departure_at + d, arrival_at = arrival_at + d, "
				+ "booking_cutoff_at = booking_cutoff_at + d FROM " + by + " WHERE id = m.ride_id");
		db.execute("UPDATE ride.ride_stops s SET planned_arrival_at = planned_arrival_at + d, "
				+ "planned_departure_at = planned_departure_at + d FROM " + by + " WHERE s.ride_id = m.ride_id");
		db.execute("UPDATE booking.bookings b SET pickup_at = pickup_at + d, dropoff_at = dropoff_at + d FROM " + by
				+ " WHERE b.ride_id = m.ride_id");
	}

	/** The same booking for so many other people, without seats. */
	static void copies(DSLContext db, UUID bookingId, int count) {
		int prefix = ThreadLocalRandom.current().nextInt(1000, 9999);
		db.execute("""
				WITH people AS (
				  INSERT INTO identity.users (id, phone_e164)
				  SELECT gen_random_uuid(), '+2517' || ?::text || lpad(n::text, 4, '0') FROM generate_series(1, ?) n
				  RETURNING id, right(phone_e164, 8) AS code
				), quotes AS (
				  INSERT INTO pricing.fare_quotes
				  SELECT (jsonb_populate_record(q, jsonb_build_object('id', p.id))).*
				  FROM people p, pricing.fare_quotes q JOIN booking.bookings b ON b.fare_quote_id = q.id
				  WHERE b.id = ?
				  RETURNING id
				)
				INSERT INTO booking.bookings
				SELECT (jsonb_populate_record(b, jsonb_build_object('id', p.id, 'booker_user_id', p.id, 'fare_quote_id', p.id,
				  'code', 'X-' || p.code))).*
				FROM people p, booking.bookings b WHERE b.id = ?""", prefix, count, bookingId, bookingId);
	}

}
