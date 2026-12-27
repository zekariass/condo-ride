package com.condoride.api.identity.infrastructure;

import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import com.condoride.api.identity.domain.User.Status;
import com.condoride.api.platform.id.Ids;
import com.condoride.jooq.identity.tables.records.AccountClosuresRecord;
import org.jooq.Condition;
import org.jooq.DSLContext;

import org.springframework.stereotype.Repository;

import static com.condoride.jooq.identity.Tables.ACCOUNT_CLOSURES;

/** Accounts that are closed and will be erased, or were. The user row is locked before any of these change. */
@Repository
public class ClosureStore {

	private static final Condition OPEN = ACCOUNT_CLOSURES.CANCELLED_AT.isNull()
		.and(ACCOUNT_CLOSURES.ERASED_AT.isNull());

	private final DSLContext db;

	ClosureStore(DSLContext db) {
		this.db = db;
	}

	public void insert(UUID userId, Status statusBefore, Instant now, Instant eraseAfter) {
		db.insertInto(ACCOUNT_CLOSURES)
			.set(ACCOUNT_CLOSURES.ID, Ids.newId())
			.set(ACCOUNT_CLOSURES.USER_ID, userId)
			.set(ACCOUNT_CLOSURES.STATUS_BEFORE, statusBefore.name())
			.set(ACCOUNT_CLOSURES.REQUESTED_AT, now)
			.set(ACCOUNT_CLOSURES.ERASE_AFTER, eraseAfter)
			.execute();
	}

	public Optional<AccountClosuresRecord> open(UUID userId) {
		return db.selectFrom(ACCOUNT_CLOSURES).where(ACCOUNT_CLOSURES.USER_ID.eq(userId)).and(OPEN).fetchOptional();
	}

	/** Accounts whose time to change one's mind is over. */
	public List<UUID> due(Instant now) {
		return db.select(ACCOUNT_CLOSURES.USER_ID)
			.from(ACCOUNT_CLOSURES)
			.where(OPEN)
			.and(ACCOUNT_CLOSURES.ERASE_AFTER.le(now))
			.orderBy(ACCOUNT_CLOSURES.ERASE_AFTER)
			.fetch(ACCOUNT_CLOSURES.USER_ID);
	}

	public void cancel(UUID id, Instant now) {
		db.update(ACCOUNT_CLOSURES).set(ACCOUNT_CLOSURES.CANCELLED_AT, now).where(ACCOUNT_CLOSURES.ID.eq(id)).execute();
	}

	public void erased(UUID id, Instant now) {
		db.update(ACCOUNT_CLOSURES).set(ACCOUNT_CLOSURES.ERASED_AT, now).where(ACCOUNT_CLOSURES.ID.eq(id)).execute();
	}

}
