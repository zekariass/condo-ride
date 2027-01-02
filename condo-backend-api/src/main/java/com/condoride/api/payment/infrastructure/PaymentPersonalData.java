package com.condoride.api.payment.infrastructure;

import java.time.Clock;
import java.util.Set;
import java.util.UUID;

import com.condoride.api.payment.application.PaymentCodes.Provider;
import com.condoride.api.payment.application.PaymentCodes.Purpose;
import com.condoride.api.payment.application.PaymentCodes.Status;
import com.condoride.api.platform.money.Money;
import com.condoride.api.platform.privacy.DataCopy.Word;
import com.condoride.api.platform.privacy.DataCopy;
import com.condoride.api.platform.privacy.DataCopy.Chapter;
import com.condoride.api.platform.privacy.OpenBusiness;
import com.condoride.api.platform.privacy.PersonalData;

import org.springframework.stereotype.Component;

/** Payments stay like the books they belong to, with the id of the account only. */
@Component
class PaymentPersonalData implements PersonalData {

	private final PaymentStore payments;

	private final Clock clock;

	PaymentPersonalData(PaymentStore payments, Clock clock) {
		this.payments = payments;
		this.clock = clock;
	}

	/** The money may arrive in a moment; and nobody can send it back to an account that is gone. */
	@Override
	public Set<OpenBusiness> openBusiness(UUID userId) {
		return payments.hasLive(userId, clock.instant()) || payments.hasWaitingRefund(userId) ? Set.of(OpenBusiness.MONEY_HELD) : Set.of();
	}

	@Override
	public void copyTo(UUID userId, DataCopy copy) {
		var table = copy.table(Chapter.PAYMENTS, "at", "transaction", "amount", "paidWith", "status", "code");
		payments.ofPayer(userId)
			.forEach(payment -> table.row(payment.getCreatedAt(), Purpose.valueOf(payment.getPurpose()),
					new Money(payment.getAmountMinor(), payment.getCurrency()), Provider.valueOf(payment.getProvider()),
					Status.valueOf(payment.getStatus()), payment.getReference()));
		payments.refundsTo(userId)
			.forEach(refund -> table.row(refund.getCreatedAt(), new Word("REFUND"),
					new Money(refund.getAmountMinor(), refund.getCurrency()), null,
					new Word("SUCCEEDED".equals(refund.getStatus()) ? "SENT" : refund.getStatus()), null));
	}

}
