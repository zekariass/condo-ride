package com.condoride.api.booking.application;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;

import com.condoride.api.booking.application.LeaveTime.Decision;
import com.condoride.api.booking.infrastructure.BookingStore;
import com.condoride.api.booking.infrastructure.BookingStore.Position;
import com.condoride.api.geo.application.PlaceService;
import com.condoride.api.geo.application.PlaceView;
import com.condoride.api.notification.application.Notice;
import com.condoride.api.notification.application.Notice.At;
import com.condoride.api.notification.application.Notice.Name;
import com.condoride.api.notification.application.Notice.Target;
import com.condoride.api.notification.application.Notice.TargetKind;
import com.condoride.api.notification.application.NoticeType;
import com.condoride.api.notification.application.Notifier;
import com.condoride.api.ride.application.RideRuns;
import com.condoride.api.ride.application.RideRuns.Progress;
import com.condoride.api.ride.application.RideRuns.StopProgress;
import com.condoride.api.ride.application.RideStatus;
import com.condoride.api.ride.application.Rides;
import com.condoride.jooq.booking.tables.records.BookingsRecord;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import org.springframework.stereotype.Component;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * Tells passengers when to leave for their stop (technical design §16): by the plan until the ride starts, by the
 * estimate afterwards.
 *
 * <p>Looks without locking and reads where the vehicles are before any transaction. Each booking that is due then has
 * a transaction of its own, which marks it and stores the message together: two instances never both do it, after a
 * crash neither has happened, and one that fails does not stop the others.
 */
@Component
class LeaveReminders {

	static final int PAGE = 500;

	private static final Logger log = LoggerFactory.getLogger(LeaveReminders.class);

	private final BookingStore bookings;

	private final Rides rides;

	private final RideRuns runs;

	private final PlaceService places;

	private final Notifier notifier;

	private final ReminderProperties properties;

	private final TransactionTemplate tx;

	private final Clock clock;

	LeaveReminders(BookingStore bookings, Rides rides, RideRuns runs, PlaceService places, Notifier notifier,
			ReminderProperties properties, TransactionTemplate tx, Clock clock) {
		this.bookings = bookings;
		this.rides = rides;
		this.runs = runs;
		this.places = places;
		this.notifier = notifier;
		this.properties = properties;
		this.tx = tx;
		this.clock = clock;
	}

	void run() {
		Instant until = clock.instant().plus(properties.lookAhead());
		int sent = 0;
		Position after = null;
		List<BookingsRecord> page;
		do {
			page = bookings.withoutLeaveReminder(until, after, PAGE);
			sent += remind(page);
			after = page.isEmpty() ? null : new Position(page.getLast().getPickupAt(), page.getLast().getId());
		}
		while (page.size() == PAGE);
		if (sent > 0) {
			log.info("{} passengers told to leave", sent);
		}
	}

	private int remind(List<BookingsRecord> page) {
		if (page.isEmpty()) {
			return 0;
		}
		Set<UUID> rideIds = page.stream().map(BookingsRecord::getRideId).collect(Collectors.toSet());
		Map<UUID, Progress> progress = runs.progress(rideIds);
		int sent = 0;
		for (BookingsRecord booking : page) {
			try {
				Progress run = progress.get(booking.getRideId());
				boolean started = run != null && run.status() == RideStatus.IN_PROGRESS;
				LeaveTime leave = leave(booking, started ? run : null);
				if (leave.decision() != Decision.WAIT
						&& Boolean.TRUE.equals(tx.execute(status -> decide(booking, leave, started)))) {
					sent++;
				}
			}
			catch (RuntimeException ex) {
				log.error("Could not remind the passenger of booking {}", booking.getId(), ex);
			}
		}
		return sent;
	}

	/** @param run {@code null} until the ride has started */
	private LeaveTime leave(BookingsRecord booking, Progress run) {
		Instant now = clock.instant();
		Instant planned = booking.getPickupAt();
		Instant expected = planned;
		if (run != null) {
			StopProgress stop = Approach.stop(run, booking.getPickupSeq()).orElseThrow();
			if (stop.passed()) {
				return new LeaveTime(planned, planned, Decision.SKIP);
			}
			expected = Approach.at(stop, planned);
		}
		Duration lead = Duration.ofMinutes(booking.getWalkMinutes()).plus(properties.leaveBuffer());
		return LeaveTime.of(planned, expected, lead, properties.latest(), booking.getConfirmedAt(), now);
	}

	/** @return whether a message was stored */
	private boolean decide(BookingsRecord booking, LeaveTime leave, boolean started) {
		// Without the ride's lock: a cancellation at this very moment is as if it had come right after the message.
		RideStatus ride = rides.find(booking.getRideId()).orElseThrow().status();
		if (!RideStatus.ACTIVE.contains(ride) || started != (ride == RideStatus.IN_PROGRESS)) {
			// Cancelled, with its bookings about to follow, or started just now: the next round knows the estimate.
			return false;
		}
		if (!bookings.leaveReminded(booking.getId(), booking.getWalkMinutes(), clock.instant())) {
			// Cancelled, changed, or another instance was faster.
			return false;
		}
		if (leave.decision() != Decision.SEND) {
			return false;
		}
		PlaceView stop = places.findAll(Set.of(booking.getPickupPlaceId())).get(booking.getPickupPlaceId());
		notifier.send(new Notice(NoticeType.LEAVE_NOW, booking.getBookerUserId(),
				Map.of("from", new Name(stop.nameEn(), stop.nameAm()), "at", new At(leave.pickupAt())),
				new Target(TargetKind.BOOKING, booking.getId(), Map.of()), "leave-now:" + booking.getId(),
				leave.usefulUntil(), leave.pickupAt()));
		return true;
	}

}
