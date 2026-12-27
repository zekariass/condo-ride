package com.condoride.api.safety.infrastructure;

import java.time.Instant;
import java.util.Arrays;
import java.util.Set;
import java.util.UUID;

import com.condoride.api.platform.privacy.DataCopy;
import com.condoride.api.platform.privacy.DataCopy.Chapter;
import com.condoride.api.platform.privacy.DataCopy.Word;
import com.condoride.api.platform.privacy.OpenBusiness;
import com.condoride.api.platform.privacy.PersonalData;
import com.condoride.api.safety.application.SosTypes;
import org.jooq.DSLContext;
import org.jooq.impl.DSL;
import org.locationtech.jts.geom.Geometry;

import org.springframework.stereotype.Repository;

import static com.condoride.jooq.safety.Tables.INCIDENTS;
import static com.condoride.jooq.safety.Tables.RATINGS;
import static com.condoride.jooq.safety.Tables.SUPPORT_CASES;
import static com.condoride.jooq.safety.Tables.SUPPORT_ENTRIES;
import static com.condoride.jooq.safety.Tables.TRIP_SHARE_LINKS;

/**
 * Stars stay, because they are somebody else's average; the words go. Calls for help and conversations stay for as long
 * as they may matter to others involved (retention period open, D-21).
 */
@Repository
class SafetyPersonalData implements PersonalData {

	private final DSLContext db;

	SafetyPersonalData(DSLContext db) {
		this.db = db;
	}

	@Override
	public Set<OpenBusiness> openBusiness(UUID userId) {
		return db.fetchExists(INCIDENTS,
				INCIDENTS.REPORTER_USER_ID.eq(userId).and(INCIDENTS.STATUS.ne(SosTypes.Status.CLOSED.name())))
						? Set.of(OpenBusiness.CALL_FOR_HELP) : Set.of();
	}

	@Override
	public void erase(UUID userId, Instant now) {
		db.update(RATINGS)
			.setNull(RATINGS.COMMENT)
			.where(RATINGS.RATER_USER_ID.eq(userId).or(RATINGS.RATEE_USER_ID.eq(userId)))
			.and(RATINGS.COMMENT.isNotNull())
			.execute();
		db.deleteFrom(TRIP_SHARE_LINKS).where(TRIP_SHARE_LINKS.CREATED_BY.eq(userId)).execute();
	}

	@Override
	public void copyTo(UUID userId, DataCopy copy) {
		var given = copy.table(Chapter.RATINGS_GIVEN, "at", "stars", "said", "text");
		db.selectFrom(RATINGS)
			.where(RATINGS.RATER_USER_ID.eq(userId))
			.orderBy(RATINGS.CREATED_AT.desc())
			.forEach(rating -> given.row(rating.getCreatedAt(), rating.getStars(),
					Arrays.stream(rating.getTags()).map(Word::new).toList(), rating.getComment()));

		// Passengers were promised that the driver does not learn who said what.
		db.select(DSL.count(), DSL.round(DSL.avg(RATINGS.STARS), 1))
			.from(RATINGS)
			.where(RATINGS.RATEE_USER_ID.eq(userId))
			.having(DSL.count().gt(0))
			.forEach(row -> copy.table(Chapter.RATINGS_RECEIVED, "ratings", "average").row(row.value1(), row.value2()));

		// What staff noted for each other is about the work on the case, and stays with them.
		var said = copy.table(Chapter.SUPPORT, "code", "topic", "at", "from", "text");
		db.select(SUPPORT_CASES.CODE, SUPPORT_CASES.TOPIC, SUPPORT_ENTRIES.AT, SUPPORT_ENTRIES.ACTOR_TYPE,
				SUPPORT_ENTRIES.TEXT)
			.from(SUPPORT_CASES)
			.join(SUPPORT_ENTRIES)
			.on(SUPPORT_ENTRIES.CASE_ID.eq(SUPPORT_CASES.ID))
			.where(SUPPORT_CASES.USER_ID.eq(userId))
			.and(SUPPORT_ENTRIES.TYPE.eq("MESSAGE"))
			.orderBy(SUPPORT_CASES.CREATED_AT, SUPPORT_CASES.ID, SUPPORT_ENTRIES.AT, SUPPORT_ENTRIES.ID)
			.forEach(row -> said.row(row.value1(), new Word(row.value2()), row.value3(),
					new Word("USER".equals(row.value4()) ? "ME" : "CONDO_RIDE"), row.value5()));

		var calls = copy.table(Chapter.CALLS_FOR_HELP, "at", "phoneWasAt", "safeAt", "closedAt");
		db.selectFrom(INCIDENTS)
			.where(INCIDENTS.REPORTER_USER_ID.eq(userId))
			.orderBy(INCIDENTS.CREATED_AT.desc())
			.forEach(call -> calls.row(call.getCreatedAt(), point(call.getLocation()), call.getSafeAt(), call.getClosedAt()));
	}

	private static String point(Geometry location) {
		return location == null ? null
				: "%.5f, %.5f".formatted(location.getCoordinate().getY(), location.getCoordinate().getX());
	}

}
