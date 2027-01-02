package com.condoride.api.settlement.application;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

import com.condoride.api.ledger.application.Direction;
import com.condoride.api.ledger.application.Ledger;
import com.condoride.api.ledger.application.Ledger.Entry;
import com.condoride.api.ledger.application.Ledger.Side;
import com.condoride.api.ledger.application.LedgerAccount;
import com.condoride.api.platform.money.Money;
import com.condoride.api.platform.web.paging.CursorPage;
import com.condoride.api.platform.web.paging.Cursors;
import com.condoride.api.platform.web.problem.ApiException;
import com.condoride.api.platform.web.problem.ErrorCode;
import com.condoride.api.settlement.application.WalletViews.TransactionType;

import org.springframework.stereotype.Service;

/**
 * What changed the commission a driver owes, their prepaid and their earnings balance, from the ledger. Every line
 * changes exactly one of the three, except FROM_PREPAID and FROM_EARNINGS, which lower the commission as well; so the
 * lines add up to the balances.
 */
@Service
public class DriverStatements {

	/** Posted by the reward module. */
	private static final String REWARD_REVERSAL = "CASH_REWARD_REVERSAL";

	private static final List<Side> SIDES = List.of(
			new Side(LedgerAccount.DRIVER_COMMISSION_RECEIVABLE, Direction.DEBIT),
			new Side(LedgerAccount.DRIVER_COMMISSION_RECEIVABLE, Direction.CREDIT),
			new Side(LedgerAccount.DRIVER_PREPAID_BALANCE, Direction.CREDIT),
			new Side(LedgerAccount.DRIVER_EARNINGS_PAYABLE, Direction.CREDIT),
			new Side(LedgerAccount.DRIVER_EARNINGS_PAYABLE, Direction.DEBIT, REWARD_REVERSAL));

	private final Ledger ledger;

	DriverStatements(Ledger ledger) {
		this.ledger = ledger;
	}

	/** Newest first. */
	public CursorPage<Line> page(UUID driverId, String cursor, Integer limit) {
		int size = Cursors.limit(limit);
		List<Entry> entries = ledger.statement(driverId, SIDES, position(cursor), size + 1);
		List<Line> lines = entries.stream().limit(size).map(DriverStatements::line).toList();
		return entries.size() <= size ? CursorPage.last(lines)
				: new CursorPage<>(lines, Cursors.encode(Long.toString(lines.getLast().id())));
	}

	private static Line line(Entry entry) {
		return new Line(entry.id(), entry.postedAt(), type(entry), entry.amount(),
				"RIDE".equals(entry.about().type()) ? entry.about().id() : null, entry.approvalId());
	}

	private static TransactionType type(Entry entry) {
		if (entry.side().account() == LedgerAccount.DRIVER_PREPAID_BALANCE) {
			return TransactionType.TO_PREPAID;
		}
		if (entry.side().account() == LedgerAccount.DRIVER_EARNINGS_PAYABLE) {
			return entry.side().direction() == Direction.DEBIT ? TransactionType.REWARD_TAKEN_BACK
					: JournalType.ONLINE_FARES.name().equals(entry.journalType()) ? TransactionType.FARES
							: TransactionType.REWARD;
		}
		return switch (JournalType.valueOf(entry.journalType())) {
			case CASH_COMMISSION -> TransactionType.COMMISSION;
			case PREPAID_APPLIED -> TransactionType.FROM_PREPAID;
			case EARNINGS_APPLIED, PROCEEDS_APPLIED -> TransactionType.FROM_EARNINGS;
			case PREPAID_DEPOSIT, DIRECT_SETTLEMENT, MANUAL_SETTLEMENT -> TransactionType.PAYMENT;
			case COMMISSION_REVERSAL -> TransactionType.CORRECTION;
			case COMMISSION_WRITE_OFF -> TransactionType.WRITE_OFF;
			case FARE_RECEIVED, ONLINE_FARES, FARE_GIVEN_BACK, REFUND_SENT -> throw new IllegalStateException(
					entry.journalType() + " does not touch what a driver owes");
		};
	}

	private static Long position(String cursor) {
		if (cursor == null || cursor.isBlank()) {
			return null;
		}
		try {
			return Long.valueOf(Cursors.decode(cursor, 1).getFirst());
		}
		catch (NumberFormatException ex) {
			throw new ApiException(ErrorCode.VALIDATION_FAILED, "problem.cursor.invalid");
		}
	}

	/**
	 * @param rideId {@code null} when it concerns several rides or none
	 * @param approvalId for what finance did, otherwise {@code null}
	 */
	public record Line(long id, Instant at, TransactionType type, Money amount, UUID rideId, UUID approvalId) {
	}

}
