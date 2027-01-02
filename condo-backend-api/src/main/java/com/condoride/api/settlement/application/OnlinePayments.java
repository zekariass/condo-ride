package com.condoride.api.settlement.application;

import java.util.List;
import java.util.Set;
import java.util.UUID;
import java.util.function.Supplier;

import com.condoride.api.ledger.application.Ledger;
import com.condoride.api.ledger.application.LedgerAccount;
import com.condoride.api.payment.application.PaymentCodes.Method;
import com.condoride.api.payment.application.PaymentCodes.Purpose;
import com.condoride.api.payment.application.PaymentView;
import com.condoride.api.payment.application.Payments;
import com.condoride.api.platform.money.Money;
import com.condoride.api.platform.web.problem.ApiException;
import com.condoride.api.platform.web.problem.ErrorCode;
import com.condoride.api.settlement.application.SettlementProperties.Deposits;
import com.condoride.api.settlement.infrastructure.LiabilityStore;
import com.condoride.jooq.settlement.tables.records.CommissionLiabilitiesRecord;
import com.condoride.jooq.settlement.tables.records.DriverCashPositionsRecord;

import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionTemplate;

/** A driver pays online: commission, or a deposit in advance. {@link OnlineReceipts} books the money when it is there. */
@Service
public class OnlinePayments {

	private final CashPositions positions;

	private final LiabilityStore liabilities;

	private final Ledger ledger;

	private final Payments payments;

	private final Deposits deposits;

	private final TransactionTemplate tx;

	OnlinePayments(CashPositions positions, LiabilityStore liabilities, Ledger ledger, Payments payments,
			SettlementProperties properties, TransactionTemplate tx) {
		this.positions = positions;
		this.liabilities = liabilities;
		this.ledger = ledger;
		this.payments = payments;
		this.deposits = properties.deposits();
		this.tx = tx;
	}

	/** Pays what is owed first; what is left may not bring the prepaid balance above the limit. */
	public PaymentView deposit(UUID driverId, long amountMinor, Method method) {
		if (!deposits.enabled()) {
			throw new ApiException(ErrorCode.FEATURE_DISABLED, "problem.settlement.depositsOff");
		}
		if (amountMinor < deposits.minAmountMinor()) {
			throw new ApiException(ErrorCode.VALIDATION_FAILED, "problem.settlement.depositTooSmall",
					deposits.minAmountMinor() / 100);
		}
		return start(driverId, () -> {
			DriverCashPositionsRecord position = positions.lock(driverId);
			long prepaid = ledger.balance(LedgerAccount.DRIVER_PREPAID_BALANCE, driverId).amountMinor();
			// Written so that no amount, however large, can overflow.
			if (amountMinor > deposits.maxPrepaidMinor() - prepaid + position.getOutstandingMinor()) {
				throw new ApiException(ErrorCode.PREPAID_LIMIT_EXCEEDED, "problem.settlement.prepaidLimit",
						deposits.maxPrepaidMinor() / 100);
			}
			return payments.open(Purpose.DRIVER_DEPOSIT, driverId, Money.etb(amountMinor), method, Set.of());
		});
	}

	/** @param liabilityIds to pay only these, whole; empty or {@code null}: everything that is owed */
	public PaymentView settle(UUID driverId, Set<UUID> liabilityIds, Method method) {
		Set<UUID> chosen = liabilityIds == null ? Set.of() : Set.copyOf(liabilityIds);
		return start(driverId, () -> {
			positions.lock(driverId);
			List<CommissionLiabilitiesRecord> open = liabilities.lockOpen(driverId)
				.stream()
				.filter(liability -> chosen.isEmpty() || chosen.contains(liability.getId()))
				.toList();
			// One that is paid already, or belongs to somebody else, would change the amount without a word.
			if (open.isEmpty() || !chosen.isEmpty() && open.size() != chosen.size()) {
				throw new ApiException(ErrorCode.INVALID_STATE, "problem.settlement.nothingToPayOnline");
			}
			long owed = open.stream().mapToLong(CommissionLiabilitiesRecord::getOutstandingMinor).sum();
			return payments.open(Purpose.DRIVER_SETTLEMENT, driverId, Money.etb(owed), method, chosen);
		});
	}

	private PaymentView start(UUID driverId, Supplier<UUID> open) {
		UUID payment = tx.execute(status -> open.get());
		return payments.begin(payment, driverId);
	}

}
