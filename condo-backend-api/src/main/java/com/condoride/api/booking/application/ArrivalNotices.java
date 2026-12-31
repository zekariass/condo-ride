package com.condoride.api.booking.application;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;

import com.condoride.api.booking.application.ArrivalTime.Decision;
import com.condoride.api.booking.infrastructure.BookingStore;
import com.condoride.api.booking.infrastructure.BookingStore.Position;
import com.condoride.api.geo.application.PlaceService;
import com.condoride.api.geo.application.PlaceView;
import com.condoride.api.notification.application.Notice;
import com.condoride.api.notification.application.Notice.At;
import com.condoride.api.notification.application.Notice.Name;
import com.condoride.api.notification.application.Notice.Param;
import com.condoride.api.notification.application.Notice.Target;
import com.condoride.api.notification.application.Notice.TargetKind;
import com.condoride.api.notification.application.Notice.Word;
import com.condoride.api.notification.application.NoticeType;
import com.condoride.api.notification.application.Notifier;
import com.condoride.api.ride.application.RideRuns;
import com.condoride.api.ride.application.RideRuns.Progress;
import com.condoride.api.ride.application.RideStatus;
import com.condoride.api.ride.application.Rides;
import com.condoride.jooq.booking.tables.records.BookingsRecord;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import org.springframework.stereotype.Component;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * Tells passengers once that the vehicle is about to come, or is there (technical design §16): by where it is, never by
 * the plan alone.
 *
 * <p>Works like {@link LeaveReminders}: looks without locking, then one transaction per booking marks it and stores the
 * message together.
 */
@Component
class ArrivalNotices {

	static final int PAGE = 500;

	private static final Logger log = LoggerFactory.getLogger(ArrivalNotices.class);

	private final BookingStore bookings;

	private final Rides rides;

	private final RideRuns runs;

	private final PlaceService places;

	private final Notifier notifier;

	private final ArrivalProperties properties;

	private final TransactionTemplate tx;

	private final Clock clock;

	ArrivalNotices(BookingStore bookings, Rides rides, RideRuns runs, PlaceService places, Notifier notifier,
			ArrivalProperties properties, TransactionTemplate tx, Clock clock) {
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
		Instant until = clock.instant().plus(properties.earliest());
		int sent = 0;
		Position after = null;
		List<BookingsRecord> page;
		do {
			page = bookings.withoutArrivalNotice(until, after, PAGE);
			sent += tell(page);
			after = page.isEmpty() ? null : new Position(page.getLast().getPickupAt(), page.getLast().getId());
		}
		while (page.size() == PAGE);
		if (sent > 0) {
			log.info("{} passengers told that their driver is arriving", sent);
		}
	}

	private int tell(List<BookingsRecord> page) {
		if (page.isEmpty()) {
			return 0;
		}
		// Only rides that are getting ready or on their way.
		Map<UUID, Progress> progress = runs
			.progress(page.stream().map(BookingsRecord::getRideId).collect(Collectors.toSet()));
		int sent = 0;
		for (BookingsRecord booking : page) {
			Progress run = progress.get(booking.getRideId());
			if (run == null) {
				continue;
			}
			try {
				ArrivalTime arrival = ArrivalTime.of(run, booking.getPickupSeq(), booking.getPickupAt(), earlier(booking),
						properties.within(), booking.getConfirmedAt(), clock.instant());
				if (arrival.decision() != Decision.WAIT
						&& Boolean.TRUE.equals(tx.execute(status -> decide(booking, arrival, run.status())))) {
					sent++;
				}
			}
			catch (RuntimeException ex) {
				log.error("Could not tell the passenger of booking {} that the driver is arriving", booking.getId(), ex);
			}
		}
		return sent;
	}

	/** The driver comes to a block before the stop (technical design §8.7); its time is that of the block. */
	private Duration earlier(BookingsRecord booking) {
		if (booking.getBlockLabel() == null) {
			return Duration.ZERO;
		}
		return rides.find(booking.getRideId())
			.orElseThrow()
			.stops()
			.stream()
			.filter(stop -> stop.seq() == booking.getPickupSeq())
			.map(stop -> Duration.between(booking.getPickupAt(), stop.plannedDepartureAt()))
			.findFirst()
			.orElseThrow();
	}

	/** @return whether a message was stored */
	private boolean decide(BookingsRecord booking, ArrivalTime arrival, RideStatus seen) {
		// Without the ride's lock, as for the reminder to leave.
		if (rides.find(booking.getRideId()).orElseThrow().status() != seen) {
			// Cancelled or over, or started just now: the next round knows more.
			return false;
		}
		if (!bookings.arrivalTold(booking.getId(), clock.instant()) || arrival.decision() == Decision.SKIP) {
			return false;
		}
		boolean here = arrival.decision() == Decision.HERE;
		notifier.send(new Notice(here ? NoticeType.DRIVER_HERE : NoticeType.DRIVER_ARRIVING, booking.getBookerUserId(),
				Map.of("from", here ? stop(booking) : where(booking), "at", new At(arrival.at())),
				new Target(TargetKind.BOOKING, booking.getId(), Map.of()), "arrival:" + booking.getId(), null,
				arrival.at()));
		return true;
	}

	/** Not the block itself: what a person typed never goes into a message. */
	private Param where(BookingsRecord booking) {
		return booking.getBlockLabel() == null ? stop(booking) : new Word("YOUR_BLOCK");
	}

	private Param stop(BookingsRecord booking) {
		PlaceView stop = places.findAll(Set.of(booking.getPickupPlaceId())).get(booking.getPickupPlaceId());
		return new Name(stop.nameEn(), stop.nameAm());
	}

}
