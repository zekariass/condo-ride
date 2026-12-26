package com.condoride.api.reward.application;

import java.util.Collection;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;
import java.util.stream.Collectors;
import java.util.stream.Stream;

import com.condoride.api.driver.application.DriverDirectory;
import com.condoride.api.driver.application.DriverDirectory.DriverContact;
import com.condoride.api.identity.application.AccountDirectory;
import com.condoride.api.identity.application.AccountDirectory.Contact;
import com.condoride.api.reward.infrastructure.CreditStore;
import com.condoride.api.reward.infrastructure.DriverRewardStore;
import com.condoride.jooq.reward.tables.records.CreditsRecord;
import com.condoride.jooq.reward.tables.records.DriverAwardsRecord;

import org.springframework.stereotype.Component;

/** Names of the people behind rewards. Knows nothing about approval requests, because those ask it for names. */
@Component
class RewardedPeople {

	private final DriverRewardStore awards;

	private final CreditStore credits;

	private final DriverDirectory drivers;

	private final AccountDirectory accounts;

	RewardedPeople(DriverRewardStore awards, CreditStore credits, DriverDirectory drivers, AccountDirectory accounts) {
		this.awards = awards;
		this.credits = credits;
		this.drivers = drivers;
		this.accounts = accounts;
	}

	/** By the id of what was given; unknown ids are left out. */
	Map<String, String> of(Collection<String> ids) {
		Map<String, String> names = new HashMap<>();
		for (String id : ids) {
			UUID given = UUID.fromString(id);
			awards.find(given)
				.map(DriverAwardsRecord::getDriverId)
				.or(() -> credits.find(given).map(CreditsRecord::getUserId))
				.ifPresent(person -> names.put(id, drivers.find(person)
					.map(DriverContact::name)
					.orElseGet(() -> name(accounts.contacts(List.of(person)).get(person)))));
		}
		return names;
	}

	/** Somebody without a name yet is shown by the masked number. */
	static String name(Contact person) {
		String name = Stream.of(person.firstName(), person.lastName())
			.filter(Objects::nonNull)
			.collect(Collectors.joining(" "));
		return name.isBlank() ? person.phoneMasked() : name;
	}

}
