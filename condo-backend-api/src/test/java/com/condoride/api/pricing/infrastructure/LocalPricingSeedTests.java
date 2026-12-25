package com.condoride.api.pricing.infrastructure;

import java.util.List;
import java.util.UUID;
import java.util.stream.Stream;

import com.condoride.api.IntegrationTest;
import com.condoride.api.geo.application.RouteService;
import com.condoride.api.pricing.application.CommissionRules;
import com.condoride.api.pricing.application.DistanceRules;
import com.condoride.api.pricing.application.FareTables;
import com.condoride.api.pricing.application.PricingCommands.ScopeType;
import org.junit.jupiter.api.Test;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.ApplicationContext;
import org.springframework.transaction.annotation.Transactional;

import static org.assertj.core.api.Assertions.assertThat;

/** Rolled back: prices of the real categories must not reach other tests. */
@IntegrationTest
class LocalPricingSeedTests {

	@Autowired
	ApplicationContext context;

	@Autowired
	DistanceRules distanceRules;

	@Autowired
	CommissionRules commissionRules;

	@Autowired
	FareTables fareTables;

	@Autowired
	RouteService routes;

	@Test
	void isNotABeanOutsideTheLocalProfile() {
		assertThat(context.getBeanNamesForType(LocalPricingSeed.class)).isEmpty();
	}

	@Test
	@Transactional
	void seedsApprovedPricesOnce() {
		LocalPricingSeed seed = new LocalPricingSeed(distanceRules, commissionRules, fareTables, routes);
		seed.seed();
		List<UUID> first = ids();
		seed.seed();

		assertThat(ids()).isEqualTo(first);
		for (String category : List.of("CAR", "MINIVAN", "MINIBUS")) {
			assertThat(distanceRules.list(category, null)).isNotEmpty();
		}
		assertThat(commissionRules.list()).anyMatch(rule -> rule.scopeType() == ScopeType.GLOBAL);
	}

	private List<UUID> ids() {
		return Stream
			.of(distanceRules.list(null, null).stream().map(rule -> rule.id()),
					commissionRules.list().stream().map(rule -> rule.id()),
					fareTables.list(null, null, null).stream().map(table -> table.id()))
			.flatMap(ids -> ids)
			.toList();
	}

}
