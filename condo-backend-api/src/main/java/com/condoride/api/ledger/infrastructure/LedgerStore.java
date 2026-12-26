package com.condoride.api.ledger.infrastructure;

import java.time.Instant;
import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import com.condoride.api.ledger.application.Direction;
import com.condoride.api.ledger.application.Journal.Line;
import com.condoride.api.ledger.application.Journal.Ref;
import com.condoride.api.ledger.application.Ledger.Entry;
import com.condoride.api.ledger.application.Ledger.Side;
import com.condoride.api.ledger.application.LedgerAccount;
import com.condoride.api.platform.id.Ids;
import com.condoride.api.platform.money.Money;
import com.condoride.jooq.ledger.tables.records.LedgerJournalsRecord;
import com.condoride.jooq.ledger.tables.records.LedgerPostingsRecord;
import org.jooq.Condition;
import org.jooq.DSLContext;
import org.jooq.Field;
import org.jooq.Record;
import org.jooq.impl.DSL;
import org.jooq.impl.SQLDataType;

import org.springframework.stereotype.Repository;

import static com.condoride.jooq.ledger.Tables.ACCOUNT_BALANCES;
import static com.condoride.jooq.ledger.Tables.LEDGER_ACCOUNTS;
import static com.condoride.jooq.ledger.Tables.LEDGER_JOURNALS;
import static com.condoride.jooq.ledger.Tables.LEDGER_POSTINGS;

/** Accounts, journals, postings and balances. */
@Repository
public class LedgerStore {

	private final DSLContext db;

	LedgerStore(DSLContext db) {
		this.db = db;
	}

	/** @return {@code false} when the key exists; waits for another transaction that is posting it */
	public boolean insert(LedgerJournalsRecord journal) {
		return db.insertInto(LEDGER_JOURNALS)
			.set(journal)
			.onConflict(LEDGER_JOURNALS.IDEMPOTENCY_KEY)
			.doNothing()
			.execute() == 1;
	}

	public void insert(LedgerPostingsRecord posting) {
		db.insertInto(LEDGER_POSTINGS).set(posting).execute();
	}

	public LedgerJournalsRecord byKey(String key) {
		return db.selectFrom(LEDGER_JOURNALS).where(LEDGER_JOURNALS.IDEMPOTENCY_KEY.eq(key)).fetchSingle();
	}

	public List<Line> lines(UUID journalId) {
		return db
			.select(LEDGER_ACCOUNTS.CODE, LEDGER_ACCOUNTS.OWNER_ID, LEDGER_POSTINGS.DIRECTION,
					LEDGER_POSTINGS.AMOUNT_MINOR, LEDGER_POSTINGS.CURRENCY, LEDGER_POSTINGS.SUB_REF_TYPE,
					LEDGER_POSTINGS.SUB_REF_ID)
			.from(LEDGER_POSTINGS)
			.join(LEDGER_ACCOUNTS)
			.on(LEDGER_ACCOUNTS.ID.eq(LEDGER_POSTINGS.ACCOUNT_ID))
			.where(LEDGER_POSTINGS.JOURNAL_ID.eq(journalId))
			.fetch(row -> new Line(LedgerAccount.ofCode(row.value1()), row.value2(), Direction.valueOf(row.value3()),
					new Money(row.value4(), row.value5()),
					row.value6() == null ? null : new Ref(row.value6(), row.value7())));
	}

	/** The account of this owner, created if this is its first use. */
	public StoredAccount account(LedgerAccount account, UUID ownerId, String currency) {
		StoredAccount found = find(account, ownerId, currency);
		if (found != null) {
			return found;
		}
		db.insertInto(LEDGER_ACCOUNTS)
			.set(LEDGER_ACCOUNTS.ID, Ids.newId())
			.set(LEDGER_ACCOUNTS.CODE, account.code())
			.set(LEDGER_ACCOUNTS.ACCOUNT_TYPE, account.type().name())
			.set(LEDGER_ACCOUNTS.OWNER_TYPE, account.owner().name())
			.set(LEDGER_ACCOUNTS.OWNER_ID, ownerId)
			.set(LEDGER_ACCOUNTS.CURRENCY, currency)
			.set(LEDGER_ACCOUNTS.NORMAL_BALANCE, account.normalBalance().name())
			.set(LEDGER_ACCOUNTS.ALLOW_NEGATIVE, account.mayBeNegative())
			.onConflictDoNothing()
			.execute();
		StoredAccount created = find(account, ownerId, currency);
		db.insertInto(ACCOUNT_BALANCES)
			.set(ACCOUNT_BALANCES.ACCOUNT_ID, created.id())
			.onConflictDoNothing()
			.execute();
		return created;
	}

	private StoredAccount find(LedgerAccount account, UUID ownerId, String currency) {
		return db.select(LEDGER_ACCOUNTS.ID, LEDGER_ACCOUNTS.ALLOW_NEGATIVE)
			.from(LEDGER_ACCOUNTS)
			.where(LEDGER_ACCOUNTS.CODE.eq(account.code()))
			.and(LEDGER_ACCOUNTS.OWNER_TYPE.eq(account.owner().name()))
			.and(ownerId == null ? LEDGER_ACCOUNTS.OWNER_ID.isNull() : LEDGER_ACCOUNTS.OWNER_ID.eq(ownerId))
			.and(LEDGER_ACCOUNTS.CURRENCY.eq(currency))
			.fetchOne(row -> new StoredAccount(row.value1(), account, row.value2()));
	}

	/** @return {@code false}, with nothing changed, when the balance without its holds would fall below zero */
	public boolean move(UUID accountId, long change, UUID journalId, boolean mayBeNegative) {
		Field<Long> lastPosting = db.select(DSL.max(LEDGER_POSTINGS.ID))
			.from(LEDGER_POSTINGS)
			.where(LEDGER_POSTINGS.JOURNAL_ID.eq(journalId))
			.and(LEDGER_POSTINGS.ACCOUNT_ID.eq(accountId))
			.asField();
		Condition allowed = mayBeNegative ? DSL.noCondition()
				: ACCOUNT_BALANCES.BALANCE_MINOR.plus(change).ge(ACCOUNT_BALANCES.HELD_MINOR);
		return db.update(ACCOUNT_BALANCES)
			.set(ACCOUNT_BALANCES.BALANCE_MINOR, ACCOUNT_BALANCES.BALANCE_MINOR.plus(change))
			.set(ACCOUNT_BALANCES.LAST_POSTING_ID, lastPosting)
			.set(ACCOUNT_BALANCES.VERSION, ACCOUNT_BALANCES.VERSION.plus(1))
			.where(ACCOUNT_BALANCES.ACCOUNT_ID.eq(accountId))
			.and(allowed)
			.execute() == 1;
	}

	/** @param ownerIds {@code null}: everybody whose balance is not zero */
	public Map<UUID, Long> balances(LedgerAccount account, Collection<UUID> ownerIds) {
		return db.select(LEDGER_ACCOUNTS.OWNER_ID, ACCOUNT_BALANCES.BALANCE_MINOR)
			.from(LEDGER_ACCOUNTS)
			.join(ACCOUNT_BALANCES)
			.on(ACCOUNT_BALANCES.ACCOUNT_ID.eq(LEDGER_ACCOUNTS.ID))
			.where(LEDGER_ACCOUNTS.CODE.eq(account.code()))
			.and(LEDGER_ACCOUNTS.CURRENCY.eq(Money.ETB))
			.and(ownerIds == null ? ACCOUNT_BALANCES.BALANCE_MINOR.ne(0L) : LEDGER_ACCOUNTS.OWNER_ID.in(ownerIds))
			.fetchMap(LEDGER_ACCOUNTS.OWNER_ID, ACCOUNT_BALANCES.BALANCE_MINOR);
	}

	public List<Entry> statement(UUID ownerId, Collection<Side> sides, Long before, int limit) {
		Condition wanted = DSL.or(sides.stream()
			.map(side -> LEDGER_ACCOUNTS.CODE.eq(side.account().code())
				.and(LEDGER_POSTINGS.DIRECTION.eq(side.direction().name()))
				.and(side.journalType() == null ? DSL.noCondition()
						: LEDGER_JOURNALS.JOURNAL_TYPE.eq(side.journalType())))
			.toList());
		return db
			.select(LEDGER_POSTINGS.ID, LEDGER_JOURNALS.ID, LEDGER_JOURNALS.JOURNAL_TYPE, LEDGER_JOURNALS.POSTED_AT,
					LEDGER_ACCOUNTS.CODE, LEDGER_POSTINGS.DIRECTION, LEDGER_POSTINGS.AMOUNT_MINOR,
					LEDGER_POSTINGS.CURRENCY, LEDGER_POSTINGS.SUB_REF_TYPE, LEDGER_POSTINGS.SUB_REF_ID,
					LEDGER_JOURNALS.BUSINESS_REF_TYPE, LEDGER_JOURNALS.BUSINESS_REF_ID, LEDGER_JOURNALS.APPROVAL_ID)
			.from(LEDGER_POSTINGS)
			.join(LEDGER_ACCOUNTS)
			.on(LEDGER_ACCOUNTS.ID.eq(LEDGER_POSTINGS.ACCOUNT_ID))
			.join(LEDGER_JOURNALS)
			.on(LEDGER_JOURNALS.ID.eq(LEDGER_POSTINGS.JOURNAL_ID))
			.where(LEDGER_ACCOUNTS.OWNER_ID.eq(ownerId))
			.and(wanted)
			.and(before == null ? DSL.noCondition() : LEDGER_POSTINGS.ID.lt(before))
			.orderBy(LEDGER_POSTINGS.ID.desc())
			.limit(limit)
			.fetch(LedgerStore::entry);
	}

	/**
	 * Of an account of the platform, on its normal side.
	 * @param to excluded
	 */
	public long turnover(LedgerAccount account, Instant from, Instant to) {
		return db.select(DSL.coalesce(signed(DSL.val(account.normalBalance().name())), 0L))
			.from(LEDGER_POSTINGS)
			.join(LEDGER_ACCOUNTS)
			.on(LEDGER_ACCOUNTS.ID.eq(LEDGER_POSTINGS.ACCOUNT_ID))
			.join(LEDGER_JOURNALS)
			.on(LEDGER_JOURNALS.ID.eq(LEDGER_POSTINGS.JOURNAL_ID))
			.where(LEDGER_ACCOUNTS.CODE.eq(account.code()))
			.and(LEDGER_JOURNALS.OCCURRED_AT.ge(from))
			.and(LEDGER_JOURNALS.OCCURRED_AT.lt(to))
			.fetchSingle()
			.value1();
	}

	private static Entry entry(Record row) {
		Ref about = row.get(LEDGER_POSTINGS.SUB_REF_TYPE) == null
				? new Ref(row.get(LEDGER_JOURNALS.BUSINESS_REF_TYPE), row.get(LEDGER_JOURNALS.BUSINESS_REF_ID))
				: new Ref(row.get(LEDGER_POSTINGS.SUB_REF_TYPE), row.get(LEDGER_POSTINGS.SUB_REF_ID));
		return new Entry(row.get(LEDGER_POSTINGS.ID), row.get(LEDGER_JOURNALS.ID),
				row.get(LEDGER_JOURNALS.JOURNAL_TYPE), row.get(LEDGER_JOURNALS.POSTED_AT),
				new Side(LedgerAccount.ofCode(row.get(LEDGER_ACCOUNTS.CODE)),
						Direction.valueOf(row.get(LEDGER_POSTINGS.DIRECTION))),
				new Money(row.get(LEDGER_POSTINGS.AMOUNT_MINOR), row.get(LEDGER_POSTINGS.CURRENCY)), about,
				row.get(LEDGER_JOURNALS.APPROVAL_ID));
	}

	public List<UUID> unbalancedJournals() {
		return db.selectDistinct(LEDGER_JOURNALS.ID)
			.from(LEDGER_JOURNALS)
			.leftJoin(LEDGER_POSTINGS)
			.on(LEDGER_POSTINGS.JOURNAL_ID.eq(LEDGER_JOURNALS.ID))
			.groupBy(LEDGER_JOURNALS.ID, LEDGER_POSTINGS.CURRENCY)
			.having(DSL.count(LEDGER_POSTINGS.ID).lt(2).or(signed(DSL.val(Direction.DEBIT.name())).ne(DSL.val(0L))))
			.fetch(LEDGER_JOURNALS.ID);
	}

	public List<UUID> wrongBalances() {
		Field<Long> sum = DSL.coalesce(signed(LEDGER_ACCOUNTS.NORMAL_BALANCE), 0L);
		Field<Long> balance = DSL.coalesce(ACCOUNT_BALANCES.BALANCE_MINOR, 0L);
		return db.select(LEDGER_ACCOUNTS.ID)
			.from(LEDGER_ACCOUNTS)
			.leftJoin(ACCOUNT_BALANCES)
			.on(ACCOUNT_BALANCES.ACCOUNT_ID.eq(LEDGER_ACCOUNTS.ID))
			.leftJoin(LEDGER_POSTINGS)
			.on(LEDGER_POSTINGS.ACCOUNT_ID.eq(LEDGER_ACCOUNTS.ID))
			.groupBy(LEDGER_ACCOUNTS.ID, ACCOUNT_BALANCES.ACCOUNT_ID, ACCOUNT_BALANCES.BALANCE_MINOR)
			.having(balance.ne(sum).or(LEDGER_ACCOUNTS.ALLOW_NEGATIVE.isFalse().and(balance.lt(0L))))
			.fetch(LEDGER_ACCOUNTS.ID);
	}

	/** Sum of the postings, those on the given side counting as positive. */
	private static Field<Long> signed(Field<String> positiveSide) {
		return DSL
			.sum(DSL.when(LEDGER_POSTINGS.DIRECTION.eq(positiveSide), LEDGER_POSTINGS.AMOUNT_MINOR)
				.otherwise(LEDGER_POSTINGS.AMOUNT_MINOR.neg()))
			.cast(SQLDataType.BIGINT);
	}

	/** @param mayBeNegative as stored */
	public record StoredAccount(UUID id, LedgerAccount account, boolean mayBeNegative) {
	}

}
