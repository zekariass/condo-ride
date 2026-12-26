package com.condoride.api.booking.application;

import java.time.Instant;
import java.util.Collection;
import java.util.Map;
import java.util.UUID;

import com.condoride.api.booking.infrastructure.BookingFiguresStore;

import org.springframework.stereotype.Service;

/** What was booked on trips and who came, only in numbers: for reports. Trips without bookings are left out. */
@Service
public class BookingFigures {

	private final BookingFiguresStore store;

	BookingFigures(BookingFiguresStore store) {
		this.store = store;
	}

	/** By trip. */
	public Map<UUID, Figures> of(Collection<UUID> rideIds) {
		return rideIds.isEmpty() ? Map.of() : store.of(rideIds);
	}

	/** What was booked on these trips at that moment, all together. */
	public Booked bookedAt(Collection<UUID> rideIds, Instant at) {
		return rideIds.isEmpty() ? new Booked(0, 0) : store.bookedAt(rideIds, at);
	}

	/**
	 * @param passengers who were in the vehicle, one per seat
	 * @param joinedOnTheWay of them, those who joined after the trip had started
	 * @param noShows seats of bookings whose passengers did not come
	 * @param cancelled bookings, whoever cancelled them
	 * @param faresMinor what the passengers' seats cost, in santim
	 */
	public record Figures(int passengers, int joinedOnTheWay, int noShows, int cancelled, long faresMinor) {

		public static final Figures NONE = new Figures(0, 0, 0, 0, 0);

	}

	public record Booked(int seats, long faresMinor) {
	}

}
