package com.condoride.api.ledger.application;

import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.Callable;
import java.util.stream.Collectors;
import java.util.stream.Stream;

import com.condoride.api.IntegrationTest;
import com.condoride.api.ledger.application.Journal.Actor;
import com.condoride.api.ledger.application.Journal.Lines;
import com.condoride.api.ledger.application.Journal.Ref;
import com.condoride.api.platform.money.Money;
import com.condoride.api.ride.application.RideFixtures;
import org.jooq.DSLContext;
import org.junit.jupiter.api.Test;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.transaction.IllegalTransactionStateException;
import org.springframework.transaction.support.TransactionTemplate;

import static com.condoride.api.ledger.application.LedgerAccount.BANK;
import static com.condoride.api.ledger.application.LedgerAccount.COMMISSION_REVENUE;
import static com.condoride.api.ledger.application.LedgerAccount.DRIVER_ADJUSTMENTS_RECEIVABLE;
import static com.condoride.api.ledger.application.LedgerAccount.DRIVER_PREPAID_BALANCE;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatExceptionOfType;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;
import static org.assertj.core.api.Assertions.assertThatIllegalStateException;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * The ledger and what the database refuses (payments document §1, §7). On account 1320, not 1310: the finance checks would
 * rightly miss the liabilities behind commission that these tests make up.
 */
@IntegrationTest
class LedgerTests {

	@Autowired
	Ledger ledger;

	@Autowired
	LedgerChecks checks;

	@Autowired
	DSLContext db;

	@Autowired
	TransactionTemplate tx;

	private final UUID driver = UUID.randomUUID();

	private UUID post(Journal journal) {
		return tx.execute(status -> ledger.post(journal));
	}

	private static Journal journal(String key, List<Journal.Line> lines) {
		return new Journal("TEST", key, new Ref("DRIVER", new UUID(1, 1)), null, Instant.parse("2026-10-05T09:00:00Z"),
				Actor.SYSTEM, null, lines);
	}

	private Journal commission(String key, long santim) {
		return journal(key, new Lines(driver).debit(DRIVER_ADJUSTMENTS_RECEIVABLE, Money.etb(santim))
			.credit(COMMISSION_REVENUE, Money.etb(santim))
			.list());
	}

	private static String key() {
		return "TEST:" + UUID.randomUUID();
	}

	private long owed(UUID owner) {
		return ledger.balance(DRIVER_ADJUSTMENTS_RECEIVABLE, owner).amountMinor();
	}

	@Test
	void theMigrationHasThePlatformAccountsOfTheChart() {
		assertThat(db.resultQuery("SELECT code || ' ' || account_type || ' ' || normal_balance || ' ' || allow_negative "
				+ "FROM ledger.ledger_accounts WHERE owner_type = 'PLATFORM'").fetch(0, String.class))
			.containsExactlyInAnyOrderElementsOf(Stream.of(LedgerAccount.values())
				.filter(account -> account.owner() == LedgerAccount.Owner.PLATFORM)
				.map(account -> account.code() + " " + account.type() + " " + account.normalBalance() + " true")
				.toList());
	}

	@Test
	void postingTwiceIsPostingOnce() {
		String key = key();
		UUID first = post(commission(key, 500));
		assertThat(post(commission(key, 500))).isEqualTo(first);
		assertThat(owed(driver)).isEqualTo(500);
		assertThatIllegalStateException().isThrownBy(() -> post(commission(key, 501)));
		assertThat(owed(driver)).isEqualTo(500);
	}

	@Test
	void aJournalThatDoesNotBalanceCannotBeMade() {
		assertThatIllegalArgumentException().isThrownBy(() -> journal(key(),
				new Lines(driver).debit(DRIVER_ADJUSTMENTS_RECEIVABLE, Money.etb(2)).credit(COMMISSION_REVENUE, Money.etb(1))
					.list()));
		assertThatIllegalArgumentException()
			.isThrownBy(() -> journal(key(), new Lines(driver).debit(BANK, Money.etb(0)).list()));
	}

	@Test
	void postingNeedsATransaction() {
		assertThatExceptionOfType(IllegalTransactionStateException.class)
			.isThrownBy(() -> ledger.post(commission(key(), 1)));
	}

	@Test
	void aDriversBalanceNeverFallsBelowZeroAndNothingRemains() {
		post(commission(key(), 100));
		String key = key();
		assertThatIllegalStateException().isThrownBy(() -> post(journal(key,
				new Lines(driver).debit(BANK, Money.etb(101)).credit(DRIVER_ADJUSTMENTS_RECEIVABLE, Money.etb(101)).list())));
		assertThat(owed(driver)).isEqualTo(100);
		assertThat(db.fetchValue("SELECT count(*) FROM ledger.ledger_journals WHERE idempotency_key = ?", key))
			.isEqualTo(0L);
	}

	// ------------------------------------------------------------------------------------------------ the database

	@Test
	void theDatabaseRefusesEveryChange() {
		post(commission(key(), 100));
		Map<String, String> columns = Map.of("ledger_journals", "occurred_at", "ledger_postings", "amount_minor");
		for (String table : columns.keySet()) {
			String column = columns.get(table);
			for (String statement : List.of("UPDATE ledger." + table + " SET " + column + " = " + column,
					"DELETE FROM ledger." + table,
					"TRUNCATE ledger." + table + " CASCADE")) {
				assertThatThrownBy(() -> db.execute(statement)).as(statement).hasStackTraceContaining("append-only");
			}
		}
	}

	@Test
	void theDatabaseChecksAtCommitThatEveryJournalBalances() {
		assertThatThrownBy(() -> tx.executeWithoutResult(status -> insert(UUID.randomUUID(), 100, 99)))
			.hasStackTraceContaining("does not balance");
		assertThatThrownBy(() -> tx.executeWithoutResult(status -> insert(UUID.randomUUID(), 100, 0)))
			.hasStackTraceContaining("fewer than two postings");
	}

	@Test
	void nothingCanBeAddedToAnEarlierJournal() {
		UUID journal = post(commission(key(), 100));
		assertThatThrownBy(() -> tx.executeWithoutResult(status -> postings(journal, 5, 5)))
			.hasStackTraceContaining("already closed");
	}

	private void insert(UUID journal, long debit, long credit) {
		db.execute("INSERT INTO ledger.ledger_journals (id, journal_type, idempotency_key, business_ref_type, "
				+ "business_ref_id, occurred_at, actor_type) VALUES (?, 'TEST', ?, 'DRIVER', ?, now(), 'SYSTEM')", journal,
				key(), driver);
		postings(journal, debit, credit);
	}

	private void postings(UUID journal, long debit, long credit) {
		String sql = "INSERT INTO ledger.ledger_postings (journal_id, account_id, direction, amount_minor, currency) "
				+ "SELECT ?, id, ?, ?, 'ETB' FROM ledger.ledger_accounts WHERE code = ?";
		db.execute(sql, journal, "DEBIT", debit, "1010");
		if (credit > 0) {
			db.execute(sql, journal, "CREDIT", credit, "4110");
		}
	}

	// ------------------------------------------------------------------------------------------------ many at once

	@Test
	void theSameJournalFromManyThreadsIsPostedOnce() throws Exception {
		Journal journal = commission(key(), 700);
		List<Callable<UUID>> posts = Stream.generate(() -> (Callable<UUID>) () -> post(journal)).limit(12).toList();
		assertThat(Set.copyOf(RideFixtures.together(posts))).hasSize(1);
		assertThat(owed(driver)).isEqualTo(700);
	}

	/** Journals that touch the same accounts in opposite orders wait for each other instead of deadlocking. */
	@Test
	void balancesAreMovedInOneOrder() throws Exception {
		post(commission(key(), 1_000_000));
		post(journal(key(), new Lines(driver).debit(BANK, Money.etb(1_000_000))
			.credit(DRIVER_PREPAID_BALANCE, Money.etb(1_000_000))
			.list()));
		List<Callable<UUID>> posts = new ArrayList<>();
		for (int i = 0; i < 40; i++) {
			posts.add(i % 2 == 0 ? () -> post(commission(key(), 10)) : () -> post(journal(key(),
					new Lines(driver).debit(DRIVER_PREPAID_BALANCE, Money.etb(10))
						.credit(DRIVER_ADJUSTMENTS_RECEIVABLE, Money.etb(10))
						.list())));
		}
		assertThat(RideFixtures.together(posts).stream().collect(Collectors.toSet())).hasSize(40);
		assertThat(owed(driver)).isEqualTo(1_000_000);
		assertThat(ledger.balance(DRIVER_PREPAID_BALANCE, driver)).isEqualTo(Money.etb(999_800));
		assertThat(checks.unbalancedJournals()).isEmpty();
	}

}
