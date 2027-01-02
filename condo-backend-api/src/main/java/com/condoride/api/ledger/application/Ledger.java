package com.condoride.api.ledger.application;

import java.time.Instant;
import java.util.Collection;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.TreeMap;
import java.util.UUID;

import com.condoride.api.ledger.application.Journal.Line;
import com.condoride.api.ledger.application.Journal.Ref;
import com.condoride.api.ledger.infrastructure.LedgerStore;
import com.condoride.api.ledger.infrastructure.LedgerStore.StoredAccount;
import com.condoride.api.platform.id.Ids;
import com.condoride.api.platform.money.Money;
import com.condoride.api.platform.web.CorrelationId;
import com.condoride.jooq.ledger.tables.records.LedgerJournalsRecord;
import com.condoride.jooq.ledger.tables.records.LedgerPostingsRecord;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

/**
 * The double-entry ledger (payments document §1, §7). Journals are only ever added; the database refuses to change
 * them and checks at commit that each one balances.
 */
@Service
public class Ledger {

	private static final Comparator<UUID> LOCK_ORDER = Comparator.comparing(UUID::toString);

	private final LedgerStore store;

	Ledger(LedgerStore store) {
		this.store = store;
	}

	/**
	 * Posts the journal and moves the balances, in the caller's transaction. Posting the same journal again changes
	 * nothing. Balances are locked in the order of the account ids.
	 *
	 * @return the id of the journal, of the first one when it was posted before
	 * @throws IllegalStateException when the key was used for something else, or a balance would fall below zero that
	 * must not; the transaction has to be rolled back then
	 */
	@Transactional(propagation = Propagation.MANDATORY)
	public UUID post(Journal journal) {
		UUID id = Ids.newId();
		boolean isNew = store.insert(new LedgerJournalsRecord().setId(id)
			.setJournalType(journal.type())
			.setIdempotencyKey(journal.key())
			.setBusinessRefType(journal.about().type())
			.setBusinessRefId(journal.about().id())
			.setReversesJournalId(journal.reverses())
			.setOccurredAt(journal.occurredAt())
			.setActorType(journal.actor().type())
			.setActorId(journal.actor().id())
			.setApprovalId(journal.approvalId())
			.setCorrelationId(CorrelationId.current()));
		if (!isNew) {
			return first(journal);
		}
		TreeMap<UUID, StoredAccount> accounts = new TreeMap<>(LOCK_ORDER);
		Map<UUID, Long> changes = new HashMap<>();
		for (Line line : journal.lines()) {
			StoredAccount account = store.account(line.account(), line.ownerId(), line.amount().currency());
			accounts.put(account.id(), account);
			long amount = line.amount().amountMinor();
			changes.merge(account.id(), line.direction() == account.account().normalBalance() ? amount : -amount,
					Math::addExact);
			store.insert(new LedgerPostingsRecord().setJournalId(id)
				.setAccountId(account.id())
				.setDirection(line.direction().name())
				.setAmountMinor(amount)
				.setCurrency(line.amount().currency())
				.setSubRefType(line.about() == null ? null : line.about().type())
				.setSubRefId(line.about() == null ? null : line.about().id()));
		}
		accounts.forEach((accountId, account) -> {
			if (!store.move(accountId, changes.get(accountId), id, account.mayBeNegative())) {
				throw new IllegalStateException("account " + accountId + " (" + account.account().code()
						+ ") would fall below zero with " + journal.key());
			}
		});
		return id;
	}

	private UUID first(Journal journal) {
		LedgerJournalsRecord known = store.byKey(journal.key());
		boolean same = known.getJournalType().equals(journal.type())
				&& new Ref(known.getBusinessRefType(), known.getBusinessRefId()).equals(journal.about())
				&& Objects.equals(known.getReversesJournalId(), journal.reverses())
				&& Objects.equals(known.getApprovalId(), journal.approvalId())
				&& counted(store.lines(known.getId())).equals(counted(journal.lines()));
		if (!same) {
			throw new IllegalStateException("journal key " + journal.key() + " was used for something else");
		}
		return known.getId();
	}

	/** In any order; equal lines count as often as they occur. */
	private static Map<Line, Integer> counted(List<Line> lines) {
		Map<Line, Integer> counts = new HashMap<>();
		lines.forEach(line -> counts.merge(line, 1, Integer::sum));
		return counts;
	}

	/** Without a lock. An account that was never used has a balance of zero. */
	public Money balance(LedgerAccount account, UUID ownerId) {
		return Money.etb(store.balances(account, List.of(ownerId)).getOrDefault(ownerId, 0L));
	}

	/** Of an account of the platform, without a lock. */
	public Money balance(LedgerAccount account) {
		if (account.owner() != LedgerAccount.Owner.PLATFORM) {
			throw new IllegalArgumentException("account " + account.code() + " has owners");
		}
		return Money.etb(store.balances(account, null).values().stream().mapToLong(Long::longValue).sum());
	}

	/** By owner, everybody whose balance is not zero, in ETB. */
	public Map<UUID, Long> balances(LedgerAccount account) {
		return store.balances(account, null);
	}

	/**
	 * What happened on a person's accounts, newest first.
	 *
	 * @param sides only postings on these sides of these accounts
	 * @param before the last entry of the previous page, or {@code null}
	 */
	public List<Entry> statement(UUID ownerId, Collection<Side> sides, Long before, int limit) {
		return store.statement(ownerId, sides, before, limit);
	}

	/** What an account of the platform grew by in this time, less what was taken back, in ETB. */
	public Money turnover(LedgerAccount account, Instant from, Instant to) {
		return Money.etb(store.turnover(account, from, to));
	}

	/** @param journalType only postings of journals of this type; {@code null}: of all */
	public record Side(LedgerAccount account, Direction direction, String journalType) {

		public Side(LedgerAccount account, Direction direction) {
			this(account, direction, null);
		}

	}

	/**
	 * @param id grows with time
	 * @param about of the line, else of the journal
	 */
	public record Entry(long id, UUID journalId, String journalType, Instant postedAt, Side side, Money amount,
			Ref about, UUID approvalId) {
	}

}
