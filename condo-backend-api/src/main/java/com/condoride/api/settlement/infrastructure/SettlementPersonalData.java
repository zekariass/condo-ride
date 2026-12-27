package com.condoride.api.settlement.infrastructure;

import java.util.EnumSet;
import java.util.Set;
import java.util.UUID;

import com.condoride.api.ledger.application.Ledger;
import com.condoride.api.ledger.application.LedgerAccount;
import com.condoride.api.platform.money.Money;
import com.condoride.api.platform.privacy.DataCopy;
import com.condoride.api.platform.privacy.DataCopy.Chapter;
import com.condoride.api.platform.privacy.OpenBusiness;
import com.condoride.api.platform.privacy.PersonalData;
import com.condoride.api.settlement.application.DriverWallets;
import com.condoride.api.settlement.application.WalletViews.Transaction;
import com.condoride.api.platform.web.paging.CursorPage;
import org.jooq.DSLContext;

import org.springframework.stereotype.Repository;

import static com.condoride.jooq.settlement.Tables.COMMISSION_LIABILITIES;
import static com.condoride.jooq.settlement.Tables.RIDE_EARNINGS;

/** The books stay, with the id of the account only. Nobody leaves with a debt, or without their money. */
@Repository
class SettlementPersonalData implements PersonalData {

	private static final int PAGE = 100;

	private final DSLContext db;

	private final LiabilityStore liabilities;

	private final Ledger ledger;

	private final DriverWallets wallets;

	SettlementPersonalData(DSLContext db, LiabilityStore liabilities, Ledger ledger, DriverWallets wallets) {
		this.db = db;
		this.liabilities = liabilities;
		this.ledger = ledger;
		this.wallets = wallets;
	}

	@Override
	public Set<OpenBusiness> openBusiness(UUID userId) {
		Set<OpenBusiness> open = EnumSet.noneOf(OpenBusiness.class);
		if (liabilities.owed(userId).amountMinor() > 0) {
			open.add(OpenBusiness.COMMISSION_OWED);
		}
		for (LedgerAccount account : Set.of(LedgerAccount.DRIVER_PREPAID_BALANCE, LedgerAccount.DRIVER_EARNINGS_PAYABLE,
				LedgerAccount.PASSENGER_DEPOSITED_BALANCE)) {
			if (!ledger.balance(account, userId).isZero()) {
				open.add(OpenBusiness.MONEY_HELD);
			}
		}
		return open;
	}

	@Override
	public void copyTo(UUID userId, DataCopy copy) {
		var rides = copy.table(Chapter.COMMISSION, "completedAt", "riders", "cashFares", "paidInApp", "commission", "waived",
				"stillOwed");
		db.select(RIDE_EARNINGS.fields())
			.select(COMMISSION_LIABILITIES.OUTSTANDING_MINOR)
			.from(RIDE_EARNINGS)
			.leftJoin(COMMISSION_LIABILITIES)
			.on(COMMISSION_LIABILITIES.RIDE_ID.eq(RIDE_EARNINGS.RIDE_ID))
			.where(RIDE_EARNINGS.DRIVER_ID.eq(userId))
			.orderBy(RIDE_EARNINGS.COMPLETED_AT.desc())
			.forEach(row -> {
				Long owed = row.get(COMMISSION_LIABILITIES.OUTSTANDING_MINOR);
				rides.row(row.get(RIDE_EARNINGS.COMPLETED_AT), row.get(RIDE_EARNINGS.RIDERS),
						Money.etb(row.get(RIDE_EARNINGS.CASH_FARES_MINOR)),
						Money.etb(row.get(RIDE_EARNINGS.DIGITAL_FARES_MINOR)),
						Money.etb(row.get(RIDE_EARNINGS.COMMISSION_CASH_MINOR)
								+ row.get(RIDE_EARNINGS.COMMISSION_DIGITAL_MINOR)),
						Money.etb(row.get(RIDE_EARNINGS.WAIVED_MINOR)), Money.etb(owed == null ? 0 : owed));
			});

		var statement = copy.table(Chapter.STATEMENT, "at", "transaction", "amount");
		String cursor = null;
		do {
			CursorPage<Transaction> page = wallets.transactions(userId, cursor, PAGE);
			page.items().forEach(line -> statement.row(line.at(), line.type(), line.amount()));
			cursor = page.nextCursor();
		}
		while (cursor != null);
	}

}
