package com.condoride.api.settlement.application.finance;

import java.time.Instant;
import java.time.LocalDate;
import java.util.Map;
import java.util.UUID;
import java.util.function.Consumer;

import com.condoride.api.admin.application.ApprovalHandler;
import com.condoride.api.payment.application.Refunds.Transfer;
import com.condoride.api.platform.money.Money;
import com.condoride.api.settlement.application.DriverAccounts;
import com.condoride.api.settlement.application.DriverAccounts.Decision;
import com.condoride.api.settlement.application.DriverAccounts.Limits;
import com.condoride.api.settlement.application.SentRefunds;

import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/** What happens when a finance request is approved, one handler per type. */
@Configuration(proxyBeanMethods = false)
class FinanceHandlers {

	@Bean
	ApprovalHandler manualSettlementHandler(DriverAccounts accounts) {
		return new Handler(FinancePayload.MANUAL_SETTLEMENT, request -> accounts.settleManually(decision(request),
				driver(request.payload()), Money.etb(number(request.payload(), FinancePayload.AMOUNT_MINOR))));
	}

	@Bean
	ApprovalHandler liabilityReversalHandler(DriverAccounts accounts) {
		return new Handler(FinancePayload.LIABILITY_REVERSAL,
				request -> accounts.reverse(decision(request), UUID.fromString(request.targetId())));
	}

	@Bean
	ApprovalHandler liabilityWriteOffHandler(DriverAccounts accounts) {
		return new Handler(FinancePayload.LIABILITY_WRITE_OFF,
				request -> accounts.writeOff(decision(request), UUID.fromString(request.targetId())));
	}

	@Bean
	ApprovalHandler cashOverrideHandler(DriverAccounts accounts) {
		return new Handler(FinancePayload.CASH_OVERRIDE, request -> {
			String until = (String) request.payload().get(FinancePayload.UNTIL);
			accounts.override(decision(request), driver(request.payload()), until == null ? null : Instant.parse(until));
		});
	}

	@Bean
	ApprovalHandler cashLimitsHandler(DriverAccounts accounts) {
		return new Handler(FinancePayload.CASH_LIMITS, request -> {
			Map<String, Object> payload = request.payload();
			Limits limits = payload.containsKey(FinancePayload.MAX_RIDES)
					? new Limits((int) number(payload, FinancePayload.MAX_RIDES),
							Money.etb(number(payload, FinancePayload.MAX_AMOUNT_MINOR)))
					: null;
			accounts.setLimits(decision(request),
					payload.containsKey(FinancePayload.GENERAL_LIMITS) ? null : driver(payload), limits);
		});
	}

	@Bean
	ApprovalHandler refundSentHandler(SentRefunds refunds) {
		return new Handler(FinancePayload.REFUND_SENT, request -> {
			Map<String, Object> payload = request.payload();
			refunds.sent(UUID.fromString(request.targetId()),
					new Transfer((String) payload.get(FinancePayload.METHOD),
							(String) payload.get(FinancePayload.REFERENCE),
							LocalDate.parse((String) payload.get(FinancePayload.SENT_ON)), request.requestedBy(),
							request.id()));
		});
	}

	private static Decision decision(ApprovalHandler.Approved request) {
		return new Decision(request.id(), request.requestedBy(), request.approvedBy(), request.reason());
	}

	private static UUID driver(Map<String, Object> payload) {
		return UUID.fromString((String) payload.get(FinancePayload.DRIVER_ID));
	}

	private static long number(Map<String, Object> payload, String member) {
		return ((Number) payload.get(member)).longValue();
	}

	private record Handler(String type, Consumer<Approved> action) implements ApprovalHandler {

		@Override
		public void execute(Approved request) {
			action.accept(request);
		}

	}

}
