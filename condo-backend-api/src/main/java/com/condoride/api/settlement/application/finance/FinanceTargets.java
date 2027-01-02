package com.condoride.api.settlement.application.finance;

import java.util.Collection;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.function.Function;
import java.util.stream.Collectors;

import com.condoride.api.admin.application.ApprovalTargets;
import com.condoride.api.driver.application.DriverDirectory;
import com.condoride.api.driver.application.DriverDirectory.DriverContact;
import com.condoride.api.identity.application.AccountDirectory;
import com.condoride.api.identity.application.AccountDirectory.Reachable;
import com.condoride.api.payment.application.Refunds;
import com.condoride.api.payment.application.Refunds.Owed;
import com.condoride.api.settlement.infrastructure.finance.LiabilityReads;
import com.condoride.api.settlement.infrastructure.finance.LiabilityReads.Liability;

import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/** Names for what finance requests are about: the driver, also for a liability, or the passenger of a refund. */
@Configuration(proxyBeanMethods = false)
class FinanceTargets {

	@Bean
	ApprovalTargets driverTargets(DriverDirectory drivers) {
		return new Targets(FinancePayload.TARGET_DRIVER, ids -> {
			Map<String, String> labels = new HashMap<>();
			drivers.findAll(uuids(ids)).forEach((id, driver) -> labels.put(id.toString(), driver.name()));
			return labels;
		});
	}

	@Bean
	ApprovalTargets liabilityTargets(LiabilityReads liabilities, DriverDirectory drivers) {
		return new Targets(FinancePayload.TARGET_LIABILITY, ids -> {
			List<Liability> found = liabilities.findAll(uuids(ids));
			Map<UUID, DriverContact> contacts = drivers
				.findAll(found.stream().map(Liability::driverId).collect(Collectors.toSet()));
			return found.stream()
				.collect(Collectors.toMap(liability -> liability.id().toString(),
						liability -> contacts.get(liability.driverId()).name()));
		});
	}

	@Bean
	ApprovalTargets generalTargets() {
		return new Targets(FinancePayload.TARGET_GENERAL,
				ids -> ids.stream().collect(Collectors.toMap(Function.identity(), id -> "All drivers")));
	}

	@Bean
	ApprovalTargets refundTargets(Refunds refunds, AccountDirectory accounts) {
		return new Targets(FinancePayload.TARGET_REFUND, ids -> {
			List<Owed> found = refunds.findAll(uuids(ids));
			Map<UUID, Reachable> people = accounts.reachable(found.stream().map(Owed::payerId).collect(Collectors.toSet()));
			return found.stream()
				.collect(Collectors.toMap(refund -> refund.id().toString(), refund -> label(people.get(refund.payerId()))));
		});
	}

	/** Nobody has to tell their name to travel. */
	private static String label(Reachable person) {
		return person.fullName().isBlank() ? person.phoneMasked() : person.fullName();
	}

	private static List<UUID> uuids(Collection<String> ids) {
		return ids.stream().map(UUID::fromString).toList();
	}

	private record Targets(String targetType,
			Function<Collection<String>, Map<String, String>> names) implements ApprovalTargets {

		@Override
		public Map<String, String> labels(Collection<String> targetIds) {
			return names.apply(targetIds);
		}

	}

}
