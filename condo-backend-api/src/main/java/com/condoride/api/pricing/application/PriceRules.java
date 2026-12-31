package com.condoride.api.pricing.application;

import java.time.Instant;
import java.util.Collection;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;

import com.condoride.api.platform.money.Money;
import com.condoride.api.platform.web.problem.ApiException;
import com.condoride.api.platform.web.problem.ErrorCode;
import com.condoride.api.pricing.application.Fares.Line;
import com.condoride.api.pricing.application.Fares.Price;
import com.condoride.api.pricing.application.Fares.Section;
import com.condoride.api.pricing.application.PricingCommands.ScopeType;
import com.condoride.api.pricing.domain.DirectionalRule;
import com.condoride.api.pricing.domain.DirectionalRule.Trip;
import com.condoride.api.pricing.domain.FareCalculator;
import com.condoride.api.pricing.domain.FareCalculator.Adjustment;
import com.condoride.api.pricing.domain.FareCalculator.DistanceRates;
import com.condoride.api.pricing.domain.FareCalculator.Fare;
import com.condoride.api.pricing.infrastructure.RuleKind;
import com.condoride.api.pricing.infrastructure.RuleStore;
import com.condoride.api.pricing.infrastructure.RuleStore.DirectionalPeriod;
import com.condoride.api.pricing.infrastructure.RuleStore.Rule;

import org.springframework.stereotype.Component;

import static com.condoride.jooq.pricing.Tables.COMMISSION_RULES;
import static com.condoride.jooq.pricing.Tables.DISTANCE_FARE_RULES;
import static com.condoride.jooq.pricing.Tables.FARE_TABLES;

/** Reads the rules for a trip at one instant and prices sections with them. */
@Component
class PriceRules {

	private final RuleStore rules;

	PriceRules(RuleStore rules) {
		this.rules = rules;
	}

	/** The rules in effect at the pickup; what is missing stays {@code null} until a section needs it. */
	RuleSet inEffect(Trip trip) {
		return inEffect(List.of(trip)).get(trip);
	}

	/** {@link #inEffect(Trip)} for several trips, with the same few queries however many there are. */
	Map<Trip, RuleSet> inEffect(Collection<Trip> trips) {
		if (trips.isEmpty()) {
			return Map.of();
		}
		Instant first = trips.stream().map(Trip::pickupAt).min(Instant::compareTo).orElseThrow();
		Instant last = trips.stream().map(Trip::pickupAt).max(Instant::compareTo).orElseThrow();
		Set<String> tableScopes = trips.stream().map(PriceRules::tableScope).collect(Collectors.toSet());
		Set<String> commissionScopes = trips.stream()
			.flatMap(trip -> commissionScopes(trip).stream())
			.collect(Collectors.toSet());
		Set<String> categories = trips.stream().map(Trip::categoryCode).collect(Collectors.toSet());

		Map<String, List<Rule>> tables = byScope(
				rules.inEffectBetween(RuleKind.FARE_TABLE, tableScopes, first, last));
		Map<UUID, FixedFares> fares = fareTables(tables.values().stream().flatMap(List::stream).toList());
		Map<String, List<Rule>> distances = byScope(
				rules.inEffectBetween(RuleKind.DISTANCE_RULE, categories, first, last));
		Map<String, List<Rule>> commissions = byScope(
				rules.inEffectBetween(RuleKind.COMMISSION_RULE, commissionScopes, first, last));
		List<DirectionalPeriod> directional = rules.directionalRulesBetween(first, last);

		Map<Trip, RuleSet> ruleSets = new HashMap<>();
		for (Trip trip : trips) {
			ruleSets.computeIfAbsent(trip, key -> {
				Rule table = at(tables, tableScope(trip), trip.pickupAt());
				return new RuleSet(table == null ? null : fares.get(table.id()),
						at(distances, trip.categoryCode(), trip.pickupAt()),
						DirectionalRule.pick(directional.stream()
							.filter(period -> period.contains(trip.pickupAt()))
							.map(DirectionalPeriod::rule)
							.toList(), trip).orElse(null),
						commissionScopes(trip).stream()
							.map(scope -> at(commissions, scope, trip.pickupAt()))
							.filter(Objects::nonNull)
							.findFirst()
							.orElse(null));
			});
		}
		return ruleSets;
	}

	private static String tableScope(Trip trip) {
		return FareTables.scope(trip.routeId(), trip.categoryCode());
	}

	/** The most specific first: only one commission rule applies. */
	private static List<String> commissionScopes(Trip trip) {
		return List.of(CommissionRules.scope(ScopeType.ROUTE, trip.routeId().toString()),
				CommissionRules.scope(ScopeType.CATEGORY, trip.categoryCode()),
				CommissionRules.scope(ScopeType.GLOBAL, null));
	}

	private static Map<String, List<Rule>> byScope(List<Rule> rules) {
		return rules.stream().collect(Collectors.groupingBy(Rule::scope));
	}

	/** At most one approved rule per scope is in effect at any instant (exclusion constraint). */
	private static Rule at(Map<String, List<Rule>> rules, String scope, Instant at) {
		return rules.getOrDefault(scope, List.of())
			.stream()
			.filter(rule -> rule.inEffectAt(at))
			.findFirst()
			.orElse(null);
	}

	/** {@code null} for {@code null}. */
	FixedFares fareTable(Rule table) {
		return table == null ? null : fareTables(List.of(table)).get(table.id());
	}

	private Map<UUID, FixedFares> fareTables(List<Rule> tables) {
		if (tables.isEmpty()) {
			return Map.of();
		}
		var entries = rules.entries(tables.stream().map(Rule::id).toList());
		return tables.stream()
			.collect(Collectors.toMap(Rule::id, table -> new FixedFares(table, entries.getOrDefault(table.id(), List.of())
				.stream()
				.collect(Collectors.toMap(entry -> List.of(entry.getFromPlaceId(), entry.getToPlaceId()),
						entry -> entry.getFarePerSeatMinor())))));
	}

	/** @param fares santim per seat by [from, to] */
	record FixedFares(Rule table, Map<List<UUID>, Long> fares) {
	}

	/** Each member may be {@code null}. */
	record RuleSet(FixedFares fareTable, Rule distanceRule, DirectionalRule directional, Rule commission) {

		RuleSet withFareTable(FixedFares draft) {
			return new RuleSet(draft, distanceRule, directional, commission);
		}

		RuleSet withDistanceRule(Rule draft) {
			return new RuleSet(fareTable, draft, directional, commission);
		}

		Priced price(Section section, int seats) {
			return tryPrice(section, seats).orElseThrow(() -> new ApiException(ErrorCode.FARE_NOT_AVAILABLE));
		}

		/** Empty when neither a fare table entry nor a distance rule, or no commission rule, is in effect. */
		Optional<Priced> tryPrice(Section section, int seats) {
			if (seats < 1) {
				throw new IllegalArgumentException("seats must be at least 1");
			}
			if (section.distanceM() < 0 || section.durationS() < 0) {
				throw new IllegalArgumentException("distance and duration must not be negative");
			}
			Adjustment adjustment = directional == null ? null : directional.adjustment();
			Long entry = fareTable == null ? null
					: fareTable.fares().get(List.of(section.fromPlaceId(), section.toPlaceId()));
			if (commission == null || (entry == null && distanceRule == null)) {
				return Optional.empty();
			}
			Fare fare = entry != null
					? FareCalculator.fixed(entry, fareTable.table().content().get(FARE_TABLES.ROUNDING_STEP_MINOR),
							adjustment)
					: FareCalculator.byDistance(rates(distanceRule), section.distanceM(), section.durationS(),
							adjustment);

			Money perSeat = Money.etb(fare.fareMinor());
			Money total = perSeat.times(seats);
			Money zero = Money.zero(total.currency());
			int rateBps = commission.content().get(COMMISSION_RULES.RATE_BPS);
			Money share = total.basisPoints(rateBps)
				.plus(Money.etb(commission.content().get(COMMISSION_RULES.FIXED_MINOR)));
			Price price = new Price(perSeat, total, zero, zero, zero, total, share.isGreaterThan(total) ? total : share,
					rateBps, commission.id(), entry == null ? null : fareTable.table().id(),
					fare.lines().stream().map(line -> new Line(line.code(), Money.etb(line.amountMinor()))).toList());
			return Optional.of(new Priced(price, new RuleRefs(
					entry == null ? null : fareTable.table().id(), entry == null ? null : fareTable.table().version(),
					entry == null ? distanceRule.id() : null, entry == null ? distanceRule.version() : null,
					directional == null ? null : directional.id(), commission.id(), commission.version())));
		}

		private static DistanceRates rates(Rule rule) {
			return new DistanceRates(rule.content().get(DISTANCE_FARE_RULES.BASE_MINOR),
					rule.content().get(DISTANCE_FARE_RULES.PER_KM_MINOR),
					rule.content().get(DISTANCE_FARE_RULES.PER_MIN_MINOR),
					rule.content().get(DISTANCE_FARE_RULES.MIN_FARE_MINOR),
					rule.content().get(DISTANCE_FARE_RULES.MAX_FARE_MINOR),
					rule.content().get(DISTANCE_FARE_RULES.ROUNDING_STEP_MINOR));
		}

	}

	record Priced(Price price, RuleRefs rules) {
	}

	/** Stored with a quote ({@code fare_quotes.fare_rule_ref}): exactly the rules that made the price. */
	record RuleRefs(UUID fareTableId, Integer fareTableVersion, UUID distanceRuleId, Integer distanceRuleVersion,
			UUID directionalRuleId, UUID commissionRuleId, Integer commissionRuleVersion) {
	}

}
