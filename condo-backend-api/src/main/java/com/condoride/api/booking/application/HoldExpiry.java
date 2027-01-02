package com.condoride.api.booking.application;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

import com.condoride.api.booking.infrastructure.BookingStore;
import com.condoride.api.ride.application.Rides;
import com.condoride.jooq.booking.tables.records.BookingsRecord;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import org.springframework.stereotype.Component;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * Ends bookings whose payment or driver's answer did not come in time (technical design §10.2). It looks for the rides
 * concerned without locking, then works ride by ride, each in its own transaction: the ride first and its bookings
 * after it, as everywhere. Locking bookings first would deadlock with a passenger who cancels at that moment.
 */
@Component
class HoldExpiry {

	static final int BATCH = 100;

	private static final Logger log = LoggerFactory.getLogger(HoldExpiry.class);

	private final BookingStore bookings;

	private final Rides rides;

	private final BookingTransitions transitions;

	private final TransactionTemplate tx;

	private final Clock clock;

	private final Duration grace;

	HoldExpiry(BookingStore bookings, Rides rides, BookingTransitions transitions, TransactionTemplate tx,
			BookingProperties properties, Clock clock) {
		this.grace = properties.onlinePayments().grace();
		this.bookings = bookings;
		this.rides = rides;
		this.transitions = transitions;
		this.tx = tx;
		this.clock = clock;
	}

	/**
	 * At most {@link #BATCH} rides per round; what is left waits for the next one.
	 *
	 * @param status HELD (payment) or PENDING_DRIVER_APPROVAL (driver's answer): each has its own deadline and job
	 */
	void run(BookingStatus status) {
		int expired = 0;
		for (UUID rideId : bookings.ridesWithLapsed(status, lapsedAt(status, clock.instant()), BATCH)) {
			try {
				expired += expire(rideId, status);
			}
			catch (RuntimeException ex) {
				log.error("Could not expire holds of ride {}", rideId, ex);
			}
		}
		if (expired > 0) {
			log.info("{} bookings expired", expired);
		}
	}

	/** Somebody who paid in the last moment gets the seat, so it waits a little for the provider. */
	private Instant lapsedAt(BookingStatus status, Instant now) {
		return status == BookingStatus.HELD ? now.minus(grace) : now;
	}

	private int expire(UUID rideId, BookingStatus from) {
		String reason = from == BookingStatus.HELD ? "HOLD_EXPIRED" : "DRIVER_RESPONSE_EXPIRED";
		return tx.execute(status -> {
			rides.lock(rideId);
			Instant now = clock.instant();
			List<BookingsRecord> lapsed = bookings.lockLapsed(rideId, from, lapsedAt(from, now));
			return (int) lapsed.stream().filter(booking -> transitions.expire(booking, reason, now)).count();
		});
	}

}
