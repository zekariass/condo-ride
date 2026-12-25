package com.condoride.api.pricing.application;

import java.util.List;
import java.util.Map;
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
		String table = FareTables.scope(trip.routeId(), trip.categoryCode());
		String route = CommissionRules.scope(ScopeType.ROUTE, trip.routeId().toString());
		String category = CommissionRules.scope(ScopeType.CATEGORY, trip.categoryCode());
		String global = CommissionRules.scope(ScopeType.GLOBAL, null);
		Map<String, Rule> commissions = rules.inEffect(RuleKind.COMMISSION_RULE, List.of(route, category, global),
				trip.pickupAt());
		return new RuleSet(fareTable(rules.inEffect(RuleKind.FARE_TABLE, List.of(table), trip.pickupAt()).get(table)),
				rules.inEffect(RuleKind.DISTANCE_RULE, List.of(trip.categoryCode()), trip.pickupAt())
					.get(trip.categoryCode()),
				DirectionalRule.pick(rules.directionalRules(trip.pickupAt()), trip).orElse(null),
				commissions.getOrDefault(route, commissions.getOrDefault(category, commissions.get(global))));
	}

	/** {@code null} for {@code null}. */
	FixedFares fareTable(Rule table) {
		return table == null ? null : new FixedFares(table, rules.entries(List.of(table.id()))
			.getOrDefault(table.id(), List.of())
			.stream()
			.collect(Collectors.toMap(entry -> List.of(entry.getFromPlaceId(), entry.getToPlaceId()),
					entry -> entry.getFarePerSeatMinor())));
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
				throw new ApiException(ErrorCode.FARE_NOT_AVAILABLE);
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
			Price price = new Price(perSeat, total, zero, zero, total, share.isGreaterThan(total) ? total : share,
					rateBps, commission.id(), entry == null ? null : fareTable.table().id(),
					fare.lines().stream().map(line -> new Line(line.code(), Money.etb(line.amountMinor()))).toList());
			return new Priced(price, new RuleRefs(
					entry == null ? null : fareTable.table().id(), entry == null ? null : fareTable.table().version(),
					entry == null ? distanceRule.id() : null, entry == null ? distanceRule.version() : null,
					directional == null ? null : directional.id(), commission.id(), commission.version()));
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
