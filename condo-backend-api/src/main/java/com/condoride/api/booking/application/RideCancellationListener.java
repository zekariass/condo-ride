package com.condoride.api.booking.application;

import java.time.Clock;
import java.time.Instant;
import java.util.UUID;

import com.condoride.api.booking.application.BookingTypes.CancelledBy;
import com.condoride.api.booking.infrastructure.BookingStore;
import com.condoride.api.platform.events.ProcessedEvents;
import com.condoride.api.ride.application.RideEvents.RideCancelled;
import com.condoride.api.ride.application.RideEvents.RideNotOperated;
import com.condoride.api.ride.application.Rides;
import com.condoride.jooq.booking.tables.records.BookingsRecord;

import org.springframework.modulith.events.ApplicationModuleListener;
import org.springframework.stereotype.Component;

/**
 * A ride that is cancelled or does not take place takes its bookings with it, without a fee; who had cancelled late
 * before gets the fee back. No booking can be missed:
 * booking holds the ride's lock and checks its status, and so does cancelling the ride. A booking that came first is
 * committed before the ride is cancelled, so it is found here; one that comes later is refused.
 */
@Component
class RideCancellationListener {

	private static final String BY_DRIVER = "DRIVER_CANCELLED";

	private final ProcessedEvents processed;

	private final Rides rides;

	private final BookingStore bookings;

	private final BookingTransitions transitions;

	private final Clock clock;

	RideCancellationListener(ProcessedEvents processed, Rides rides, BookingStore bookings,
			BookingTransitions transitions, Clock clock) {
		this.processed = processed;
		this.rides = rides;
		this.bookings = bookings;
		this.transitions = transitions;
		this.clock = clock;
	}

	@ApplicationModuleListener
	void on(RideCancelled event) {
		if (!processed.markProcessed("booking.ride-cancelled", event.eventId())) {
			return;
		}
		boolean byDriver = BY_DRIVER.equals(event.reasonCode());
		CancelledBy by = byDriver ? CancelledBy.DRIVER : CancelledBy.SYSTEM;
		UUID actorId = byDriver ? event.driverId() : null;
		// Why the system cancelled (a suspended driver) is not the passenger's business; the history keeps it.
		String shown = byDriver ? BY_DRIVER : "RIDE_CANCELLED";
		cancelAll(event.rideId(), by, actorId, shown, event.reasonCode());
	}

	/** Too few passengers, or nobody started it: never the passengers' fault. */
	@ApplicationModuleListener
	void on(RideNotOperated event) {
		if (processed.markProcessed("booking.ride-not-operated", event.eventId())) {
			cancelAll(event.rideId(), CancelledBy.SYSTEM, null, "RIDE_NOT_OPERATED", event.reasonCode());
		}
	}

	private void cancelAll(UUID rideId, CancelledBy by, UUID actorId, String shown, String reasonCode) {
		rides.lock(rideId);
		Instant now = clock.instant();
		for (BookingsRecord booking : bookings.activeOn(rideId)) {
			transitions.cancel(booking, by, actorId, shown, reasonCode, now);
		}
		for (BookingsRecord cancelled : bookings.cancelledWithFee(rideId)) {
			transitions.returnFee(cancelled, now);
		}
	}

}
