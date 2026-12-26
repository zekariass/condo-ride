package com.condoride.api.demand.application;

import java.util.UUID;
import java.util.concurrent.Semaphore;

import com.condoride.api.booking.application.BookingEvents.BookingCancelled;
import com.condoride.api.booking.application.BookingEvents.BookingDriverRejected;
import com.condoride.api.booking.application.BookingEvents.BookingExpired;
import com.condoride.api.booking.application.BookingEvents.PassengerNoShow;
import com.condoride.api.platform.events.ProcessedEvents;
import com.condoride.api.ride.application.RideEvents.RidePublished;
import com.condoride.api.ride.application.RideEvents.RideStarted;

import org.springframework.scheduling.annotation.Async;
import org.springframework.stereotype.Component;
import org.springframework.transaction.event.TransactionalEventListener;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * Looks for route alerts whenever a ride becomes available: published, on its way, or with seats that are free again.
 *
 * <p>Like {@code @ApplicationModuleListener} (after the commit, on another thread, delivered again until it succeeds),
 * except that the transaction starts later. The hourly round can publish hundreds of rides within seconds, and each
 * look reads a lot: only a few run at a time, and those that wait hold no database connection.
 */
@Component
class RouteAlertListener {

	private static final int AT_A_TIME = 2;

	private final RouteAlertMatching matching;

	private final ProcessedEvents processed;

	private final TransactionTemplate tx;

	private final Semaphore turns = new Semaphore(AT_A_TIME, true);

	RouteAlertListener(RouteAlertMatching matching, ProcessedEvents processed, TransactionTemplate tx) {
		this.matching = matching;
		this.processed = processed;
		this.tx = tx;
	}

	@Async
	@TransactionalEventListener
	void on(RidePublished event) {
		look(event.eventId(), event.rideId());
	}

	@Async
	@TransactionalEventListener
	void on(RideStarted event) {
		if (event.enRouteBookingEnabled()) {
			look(event.eventId(), event.rideId());
		}
	}

	@Async
	@TransactionalEventListener
	void on(BookingCancelled event) {
		look(event.eventId(), event.rideId());
	}

	@Async
	@TransactionalEventListener
	void on(BookingExpired event) {
		look(event.eventId(), event.rideId());
	}

	@Async
	@TransactionalEventListener
	void on(BookingDriverRejected event) {
		look(event.eventId(), event.rideId());
	}

	@Async
	@TransactionalEventListener
	void on(PassengerNoShow event) {
		look(event.eventId(), event.rideId());
	}

	private void look(UUID eventId, UUID rideId) {
		turns.acquireUninterruptibly();
		try {
			tx.executeWithoutResult(status -> {
				if (processed.markProcessed("demand.route-alerts", eventId)) {
					matching.match(rideId);
				}
			});
		}
		finally {
			turns.release();
		}
	}

}
