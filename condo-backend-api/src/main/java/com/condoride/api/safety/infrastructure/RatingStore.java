package com.condoride.api.safety.infrastructure;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.Collection;
import java.util.Map;
import java.util.UUID;

import com.condoride.api.safety.application.RatingTypes.Rating;
import com.condoride.api.safety.application.Ratings;
import com.condoride.jooq.safety.tables.records.RatingsRecord;
import org.jooq.DSLContext;
import org.jooq.Field;
import org.jooq.impl.DSL;

import org.springframework.stereotype.Repository;

import static com.condoride.jooq.safety.Tables.RATINGS;

@Repository
public class RatingStore {

	private final DSLContext db;

	RatingStore(DSLContext db) {
		this.db = db;
	}

	/** @return {@code false} when this person has already rated the booking; nothing changed then */
	public boolean insert(UUID id, UUID bookingId, UUID raterId, UUID rateeId, Rating rating) {
		return db.insertInto(RATINGS)
			.set(new RatingsRecord().setId(id)
				.setBookingId(bookingId)
				.setRaterUserId(raterId)
				.setRateeUserId(rateeId)
				.setStars((short) rating.stars())
				.setTags(rating.tags().stream().map(Enum::name).toArray(String[]::new))
				.setComment(rating.comment())
				.setCreatedAt(rating.createdAt()))
			.onConflict(RATINGS.BOOKING_ID, RATINGS.RATER_USER_ID)
			.doNothing()
			.execute() == 1;
	}

	/** By booking id. */
	public Map<UUID, Integer> stars(Collection<UUID> bookingIds) {
		return db.select(RATINGS.BOOKING_ID, RATINGS.STARS)
			.from(RATINGS)
			.where(RATINGS.BOOKING_ID.in(bookingIds))
			.fetchMap(RATINGS.BOOKING_ID, row -> row.value2().intValue());
	}

	/** By the rated person, of visible ratings; without any they are left out. */
	public Map<UUID, Ratings.Tally> tallies(Collection<UUID> rateeIds) {
		return db.select(RATINGS.RATEE_USER_ID, DSL.count(), DSL.sum(RATINGS.STARS))
			.from(RATINGS)
			.where(RATINGS.RATEE_USER_ID.in(rateeIds))
			.and(RATINGS.MODERATION_STATUS.eq(DSL.inline("VISIBLE")))
			.groupBy(RATINGS.RATEE_USER_ID)
			.fetchMap(RATINGS.RATEE_USER_ID, row -> new Ratings.Tally(row.value2(), row.value3().intValueExact()));
	}

	/** By the rated person, of visible ratings given before then, only from {@code atLeast} of them on. */
	public Map<UUID, Ratings.Shown> shown(Collection<UUID> rateeIds, int atLeast, Instant before) {
		Field<BigDecimal> average = DSL.round(DSL.avg(RATINGS.STARS), 1);
		return db.select(RATINGS.RATEE_USER_ID, average, DSL.count())
			.from(RATINGS)
			.where(RATINGS.RATEE_USER_ID.in(rateeIds))
			// Inlined, so that the planner can match the partial index ratings_ratee_idx.
			.and(RATINGS.MODERATION_STATUS.eq(DSL.inline("VISIBLE")))
			.and(RATINGS.CREATED_AT.lt(before))
			.groupBy(RATINGS.RATEE_USER_ID)
			.having(DSL.count().ge(atLeast))
			.fetchMap(RATINGS.RATEE_USER_ID, row -> new Ratings.Shown(row.value2().doubleValue(), row.value3()));
	}

}
