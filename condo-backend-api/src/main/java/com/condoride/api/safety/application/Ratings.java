package com.condoride.api.safety.application;

import java.time.Clock;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import com.condoride.api.booking.application.CompletedTrips;
import com.condoride.api.booking.application.CompletedTrips.Trip;
import com.condoride.api.booking.application.GivenRatings;
import com.condoride.api.platform.id.Ids;
import com.condoride.api.platform.time.TimeConfig;
import com.condoride.api.platform.web.problem.ApiException;
import com.condoride.api.platform.web.problem.ErrorCode;
import com.condoride.api.safety.application.RatingTypes.NewRating;
import com.condoride.api.safety.application.RatingTypes.Rating;
import com.condoride.api.safety.application.RatingTypes.Tag;
import com.condoride.api.safety.infrastructure.RatingStore;

import org.springframework.stereotype.Service;

/**
 * Passengers rate their driver once per trip (product requirements §20). Everybody sees an average and how many ratings
 * it comes from at most: who rated, with which words, is for operations, and the driver is not told.
 */
@Service
public class Ratings implements GivenRatings {

	/** With fewer, one person's opinion would show, and the driver could tell whose it was. */
	static final int ENOUGH = 5;

	private final CompletedTrips trips;

	private final RatingStore ratings;

	private final Clock clock;

	Ratings(CompletedTrips trips, RatingStore ratings, Clock clock) {
		this.trips = trips;
		this.ratings = ratings;
		this.clock = clock;
	}

	/** {@code NOT_FOUND} for somebody else's booking; {@code INVALID_STATE} unless completed, in time and not rated. */
	public Rating rate(UUID passengerId, UUID bookingId, NewRating request) {
		Trip trip = trips.find(passengerId, bookingId).orElseThrow(() -> new ApiException(ErrorCode.NOT_FOUND));
		if (!trip.completed()) {
			throw new ApiException(ErrorCode.INVALID_STATE, "problem.rating.notCompleted");
		}
		// Before the time limit, so that somebody who comes back later is told the truth.
		if (!ratings.stars(List.of(bookingId)).isEmpty()) {
			throw alreadyRated();
		}
		if (!trip.ratable()) {
			throw new ApiException(ErrorCode.INVALID_STATE, "problem.rating.tooLate");
		}
		List<Tag> tags = request.tags() == null ? List.of() : request.tags().stream().distinct().toList();
		String comment = request.comment() == null || request.comment().isBlank() ? null : request.comment().strip();
		// Microseconds, as stored.
		Rating rating = new Rating(request.stars(), tags, comment, clock.instant().truncatedTo(ChronoUnit.MICROS));
		if (!ratings.insert(Ids.newId(), bookingId, passengerId, trip.driverId(), rating)) {
			throw alreadyRated();
		}
		return rating;
	}

	@Override
	public Map<UUID, Integer> stars(Collection<UUID> bookingIds) {
		return ratings.stars(bookingIds);
	}

	/**
	 * What everybody may see, by driver id; drivers with fewer than {@value #ENOUGH} ratings are left out. A rating counts
	 * from the next day on, in Addis Ababa: if the number went up right after a trip, the driver would know who rated, and
	 * could work out the stars.
	 */
	public Map<UUID, Shown> shown(Collection<UUID> driverIds) {
		Instant today = clock.instant().atZone(TimeConfig.ADDIS_ABABA).truncatedTo(ChronoUnit.DAYS).toInstant();
		return ratings.shown(driverIds, ENOUGH, today);
	}

	/** All ratings of each driver, for comparing drivers only: they include those too few to show. By driver id. */
	public Map<UUID, Tally> tallies(Collection<UUID> driverIds) {
		return ratings.tallies(driverIds);
	}

	/** @param average stars with one decimal, of {@code count} ratings */
	public record Shown(double average, int count) {
	}

	/** @param stars of all {@code count} ratings together */
	public record Tally(int count, int stars) {

		public static final Tally NONE = new Tally(0, 0);

	}

	private static ApiException alreadyRated() {
		return new ApiException(ErrorCode.INVALID_STATE, "problem.rating.alreadyRated");
	}

}
