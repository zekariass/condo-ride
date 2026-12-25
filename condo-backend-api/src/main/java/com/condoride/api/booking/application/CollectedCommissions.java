package com.condoride.api.booking.application;

import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import com.condoride.api.booking.infrastructure.BookingStore;
import com.condoride.api.ride.application.CompletedRides;

import org.springframework.stereotype.Service;

/** What completed rides should have cost in commission on cash, for the nightly check of settlement. */
@Service
public class CollectedCommissions {

	private final CompletedRides rides;

	private final BookingStore bookings;

	CollectedCommissions(CompletedRides rides, BookingStore bookings) {
		this.rides = rides;
		this.bookings = bookings;
	}

	/** @param after the last ride of the previous page, or {@code null} */
	public Page completedSince(Instant since, UUID after, int limit) {
		List<UUID> completed = rides.since(since, after, limit);
		return new Page(bookings.collectedCommission(completed),
				completed.size() < limit ? null : completed.getLast());
	}

	/**
	 * @param commissionMinor in santim, by ride id; rides without commission on collected cash are left out
	 * @param next the {@code after} of the next page; {@code null} after the last one
	 */
	public record Page(Map<UUID, Long> commissionMinor, UUID next) {
	}

}
