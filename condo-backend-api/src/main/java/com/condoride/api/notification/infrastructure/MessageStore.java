package com.condoride.api.notification.infrastructure;

import java.time.Instant;
import java.util.Arrays;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;

import com.condoride.api.notification.application.NoticeType;
import com.condoride.jooq.notification.tables.records.MessagesRecord;
import org.jooq.DSLContext;

import org.springframework.stereotype.Repository;

import static com.condoride.jooq.notification.Tables.MESSAGES;
import static org.jooq.impl.DSL.condition;
import static org.jooq.impl.DSL.noCondition;
import static org.jooq.impl.DSL.row;
import static org.jooq.impl.DSL.val;

@Repository
public class MessageStore {

	/** While a new version is rolled out, the old one must not stumble over types it does not know. */
	static final Set<String> KNOWN_TYPES = Arrays.stream(NoticeType.values()).map(Enum::name).collect(Collectors.toSet());

	private final DSLContext db;

	MessageStore(DSLContext db) {
		this.db = db;
	}

	/** @return {@code false} when there is a message with this dedupe key already */
	public boolean insert(MessagesRecord message) {
		return db.insertInto(MESSAGES).set(message).onConflict(MESSAGES.DEDUPE_KEY).doNothing().execute() == 1;
	}

	/** Newest first. @param after the last one of the previous page, or {@code null} */
	public List<MessagesRecord> page(UUID userId, Position after, int limit) {
		return db.selectFrom(MESSAGES)
			.where(MESSAGES.USER_ID.eq(userId))
			.and(MESSAGES.TYPE.in(KNOWN_TYPES))
			.and(after == null ? noCondition()
					: row(MESSAGES.CREATED_AT, MESSAGES.ID).lt(after.createdAt(), after.id()))
			.orderBy(MESSAGES.CREATED_AT.desc(), MESSAGES.ID.desc())
			.limit(limit)
			.fetch();
	}

	public int unread(UUID userId) {
		return db.fetchCount(MESSAGES,
				MESSAGES.USER_ID.eq(userId).and(MESSAGES.READ_AT.isNull()).and(MESSAGES.TYPE.in(KNOWN_TYPES)));
	}

	/** Only of the user's own messages. */
	public Optional<Position> position(UUID userId, UUID messageId) {
		return db.select(MESSAGES.CREATED_AT, MESSAGES.ID)
			.from(MESSAGES)
			.where(MESSAGES.ID.eq(messageId))
			.and(MESSAGES.USER_ID.eq(userId))
			.fetchOptional(found -> new Position(found.value1(), found.value2()));
	}

	public void markRead(UUID userId, Position newest, Instant now) {
		db.update(MESSAGES)
			.set(MESSAGES.READ_AT, now)
			.where(MESSAGES.USER_ID.eq(userId))
			.and(MESSAGES.READ_AT.isNull())
			.and(row(MESSAGES.CREATED_AT, MESSAGES.ID).le(newest.createdAt(), newest.id()))
			.execute();
	}

	/** Those that lead to this. */
	public void markReadAbout(UUID userId, String kind, UUID id, Instant now) {
		db.update(MESSAGES)
			.set(MESSAGES.READ_AT, now)
			.where(MESSAGES.USER_ID.eq(userId))
			.and(MESSAGES.READ_AT.isNull())
			.and(condition("{0}->>'kind' = {1} AND {0}->>'id' = {2}", MESSAGES.TARGET, val(kind), val(id.toString())))
			.execute();
	}

	/** With their deliveries. */
	public int purgeCreatedBefore(Instant cutoff) {
		return db.deleteFrom(MESSAGES).where(MESSAGES.CREATED_AT.lt(cutoff)).execute();
	}

	/** With their deliveries. */
	public void deleteOf(UUID userId) {
		db.deleteFrom(MESSAGES).where(MESSAGES.USER_ID.eq(userId)).execute();
	}

	public record Position(Instant createdAt, UUID id) {
	}

}
