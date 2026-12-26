package com.condoride.api.settlement.application;

import java.util.Map;

import com.condoride.api.notification.application.Notice;
import com.condoride.api.notification.application.Notice.Amount;
import com.condoride.api.notification.application.Notice.Param;
import com.condoride.api.notification.application.Notice.Target;
import com.condoride.api.notification.application.Notice.TargetKind;
import com.condoride.api.notification.application.NoticeType;
import com.condoride.api.notification.application.Notifier;
import com.condoride.api.platform.money.Money;
import com.condoride.api.settlement.application.SettlementEvents.DriverCashEligibilityChanged;

import org.springframework.modulith.events.ApplicationModuleListener;
import org.springframework.stereotype.Component;

/** Tells drivers, and only them, that cash bookings are paused or possible again. */
@Component
class SettlementNotices {

	private final Notifier notifier;

	SettlementNotices(Notifier notifier) {
		this.notifier = notifier;
	}

	@ApplicationModuleListener
	void on(DriverCashEligibilityChanged event) {
		Map<String, Param> params = event.eligible() ? Map.of()
				: Map.of("amount", new Amount(Money.etb(event.outstandingMinor())));
		notifier.send(new Notice(event.eligible() ? NoticeType.CASH_RESTORED : NoticeType.CASH_PAUSED, event.driverId(),
				params, new Target(TargetKind.DRIVER_WALLET, event.driverId(), Map.of()),
				event.eventId() + ":" + event.driverId(), null, null));
	}

}
