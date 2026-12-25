package com.condoride.api.settlement.application.finance;

import java.util.Collection;
import java.util.Map;
import java.util.UUID;
import java.util.stream.Collectors;

import com.condoride.api.ledger.application.Ledger;
import com.condoride.api.ledger.application.LedgerAccount;
import com.condoride.api.platform.money.Money;

import org.springframework.stereotype.Component;

/** Prepaid balances of drivers, from the ledger. */
@Component
class DriverMoney {

	private final Ledger ledger;

	DriverMoney(Ledger ledger) {
		this.ledger = ledger;
	}

	/** By driver; drivers without a balance can be left out. */
	Map<UUID, Money> prepaid(Collection<UUID> driverIds) {
		if (driverIds.size() == 1) {
			UUID driverId = driverIds.iterator().next();
			return Map.of(driverId, ledger.balance(LedgerAccount.DRIVER_PREPAID_BALANCE, driverId));
		}
		// Few drivers have one, because it goes into the next commission at once.
		return ledger.balances(LedgerAccount.DRIVER_PREPAID_BALANCE)
			.entrySet()
			.stream()
			.filter(balance -> driverIds.contains(balance.getKey()))
			.collect(Collectors.toMap(Map.Entry::getKey, balance -> Money.etb(balance.getValue())));
	}

}
