package com.condoride.api.settlement.application;

import java.util.UUID;

import com.condoride.api.ledger.application.Journal.Actor;
import com.condoride.api.ledger.application.Journal.Ref;
import com.condoride.api.ledger.application.Ledger;
import com.condoride.api.ledger.application.LedgerAccount;
import com.condoride.api.platform.id.Ids;
import com.condoride.api.platform.money.Money;
import com.condoride.api.platform.web.problem.ApiException;
import com.condoride.api.platform.web.problem.ErrorCode;
import com.condoride.api.settlement.application.CashPositions.Cause;
import com.condoride.api.settlement.application.CashPositions.Reason;
import com.condoride.api.settlement.application.CommissionPayments.Source;
import com.condoride.api.settlement.application.CommissionPayments.SourceType;
import com.condoride.jooq.settlement.tables.records.DriverCashPositionsRecord;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** A driver pays commission with what Condo Ride owes them, such as a reward, instead of waiting for a payout. */
@Service
public class EarningsUse {

	private final CashPositions positions;

	private final CommissionPayments payments;

	private final Ledger ledger;

	EarningsUse(CashPositions positions, CommissionPayments payments, Ledger ledger) {
		this.positions = positions;
		this.payments = payments;
		this.ledger = ledger;
	}

	/** As much as possible, the oldest first; {@code INVALID_STATE} when there is nothing to pay or to pay with. */
	@Transactional
	public void payCommission(UUID driverId) {
		DriverCashPositionsRecord position = positions.lock(driverId);
		Money available = ledger.balance(LedgerAccount.DRIVER_EARNINGS_PAYABLE, driverId);
		if (available.isZero() || position.getOutstandingMinor() == 0) {
			throw new ApiException(ErrorCode.INVALID_STATE, "problem.settlement.nothingToPay");
		}
		Actor driver = Actor.driver(driverId);
		payments.payFromBalance(position,
				new Source(SourceType.EARNINGS_BALANCE, null, LedgerAccount.DRIVER_EARNINGS_PAYABLE,
						JournalType.EARNINGS_APPLIED, "EARNINGS_APPLIED:" + Ids.newId(), new Ref("DRIVER", driverId), driver,
						null),
				available);
		positions.save(position, new Cause(Reason.PAYMENT_RECEIVED, driver, null, null), false);
	}

}
