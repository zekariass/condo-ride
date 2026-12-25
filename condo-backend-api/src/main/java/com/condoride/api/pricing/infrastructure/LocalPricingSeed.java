package com.condoride.api.pricing.infrastructure;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

import com.condoride.api.geo.application.RouteService;
import com.condoride.api.geo.application.RouteViews.Location;
import com.condoride.api.geo.application.RouteViews.RouteDetail;
import com.condoride.api.platform.money.Money;
import com.condoride.api.pricing.application.Actor;
import com.condoride.api.pricing.application.CommissionRules;
import com.condoride.api.pricing.application.DistanceRules;
import com.condoride.api.pricing.application.FareTables;
import com.condoride.api.pricing.application.PricingCommands.CommissionRuleInput;
import com.condoride.api.pricing.application.PricingCommands.DistanceRuleInput;
import com.condoride.api.pricing.application.PricingCommands.FareTableEntryInput;
import com.condoride.api.pricing.application.PricingCommands.FareTableInput;
import com.condoride.api.pricing.application.PricingCommands.ScopeType;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import org.springframework.boot.context.event.ApplicationReadyEvent;
import org.springframework.context.annotation.Profile;
import org.springframework.context.event.EventListener;
import org.springframework.stereotype.Component;

/**
 * Local development only: SAMPLE prices (the real ones are open, D-09), created and approved by the system through the
 * real services. A category, route or commission that already has any rule is left alone.
 */
@Component
@Profile("local")
class LocalPricingSeed {

	private static final Logger log = LoggerFactory.getLogger(LocalPricingSeed.class);

	private static final Actor SYSTEM = Actor.system();

	private static final String NOTE = "SAMPLE values for local development";

	/** English names of the sample places of geo's dev seed. Ayat Hub → CMC Hub has no fare: the distance rule prices it. */
	private static final List<Sample> R12_CAR = List.of(new Sample("Ayat Hub", "Megenagna", 90),
			new Sample("Ayat Hub", "Meskel Square", 120), new Sample("CMC Hub", "Megenagna", 60),
			new Sample("CMC Hub", "Meskel Square", 90));

	private final DistanceRules distanceRules;

	private final CommissionRules commissionRules;

	private final FareTables fareTables;

	private final RouteService routes;

	LocalPricingSeed(DistanceRules distanceRules, CommissionRules commissionRules, FareTables fareTables,
			RouteService routes) {
		this.distanceRules = distanceRules;
		this.commissionRules = commissionRules;
		this.fareTables = fareTables;
		this.routes = routes;
	}

	/** Ready comes after every ApplicationRunner, so the sample routes exist. */
	@EventListener(ApplicationReadyEvent.class)
	void seed() {
		distanceRule("CAR", 2000, 500, 50, 3000, 25_000);
		distanceRule("MINIVAN", 1500, 400, 40, 2500, 20_000);
		distanceRule("MINIBUS", 1000, 300, 30, 2000, 15_000);
		if (commissionRules.list().stream().noneMatch(rule -> rule.scopeType() == ScopeType.GLOBAL)) {
			UUID id = commissionRules
				.create(SYSTEM, new CommissionRuleInput(ScopeType.GLOBAL, null, 1000, null, null, NOTE))
				.id();
			commissionRules.submit(SYSTEM, id);
			commissionRules.approve(SYSTEM, id);
		}
		fareTable("R-12", "CAR", R12_CAR);
		log.info("Local pricing seed ready (sample fares and commission)");
	}

	private void distanceRule(String category, long base, long perKm, long perMinute, long min, long max) {
		if (!distanceRules.list(category, null).isEmpty()) {
			return;
		}
		UUID id = distanceRules.create(SYSTEM, new DistanceRuleInput(category, Money.etb(base), Money.etb(perKm),
				Money.etb(perMinute), Money.etb(min), Money.etb(max), null, null, NOTE)).id();
		distanceRules.submit(SYSTEM, id);
		distanceRules.approve(SYSTEM, id);
	}

	private void fareTable(String routeCode, String category, List<Sample> samples) {
		RouteDetail route = routes.listPublic(null)
			.stream()
			.filter(candidate -> candidate.code().equals(routeCode))
			.findFirst()
			.orElse(null);
		if (route == null || !fareTables.list(route.id(), category, null).isEmpty()) {
			return;
		}
		// The developer may have changed the route: keep the pairs that still fit it.
		List<FareTableEntryInput> entries = new ArrayList<>();
		for (Location from : route.locations()) {
			for (Location to : route.locations()) {
				if (from.seq() < to.seq() && from.pickupAllowed() && to.dropoffAllowed()) {
					samples.stream()
						.filter(sample -> sample.from().equals(from.place().nameEn())
								&& sample.to().equals(to.place().nameEn()))
						.forEach(sample -> entries.add(
								new FareTableEntryInput(from.placeId(), to.placeId(), Money.birr(sample.birr()))));
				}
			}
		}
		UUID id = fareTables.create(SYSTEM, new FareTableInput(route.id(), category, null, null, NOTE, entries)).id();
		fareTables.submit(SYSTEM, id);
		fareTables.approve(SYSTEM, id);
	}

	private record Sample(String from, String to, long birr) {
	}

}
