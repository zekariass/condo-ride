package com.condoride.api.pricing.application;

import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

import com.condoride.api.geo.application.RouteViews.Location;
import com.condoride.api.geo.application.RouteViews.RouteDetail;
import com.condoride.api.platform.web.problem.FieldErrors;
import com.condoride.api.pricing.application.Fares.Price;
import com.condoride.api.pricing.application.Fares.Section;
import com.condoride.api.pricing.application.PriceRules.RuleSet;
import com.condoride.api.pricing.application.PricingCommands.PreviewRequest;
import com.condoride.api.pricing.application.PricingViews.FarePreview;
import com.condoride.api.pricing.application.PricingViews.FareSource;
import com.condoride.api.pricing.application.PricingViews.PreviewLine;
import com.condoride.api.pricing.application.PricingViews.PreviewPrice;
import com.condoride.api.pricing.application.PricingViews.PreviewSection;
import com.condoride.api.pricing.domain.DirectionalRule.Trip;
import com.condoride.api.pricing.domain.RuleStatus;
import com.condoride.api.pricing.infrastructure.RuleKind;
import com.condoride.api.pricing.infrastructure.RuleStore;
import com.condoride.api.pricing.infrastructure.RuleStore.Rule;

import org.springframework.stereotype.Service;

/** What every section of a route would cost, with the rules in effect or with drafts in their place. Stores nothing. */
@Service
public class FarePreviews {

	private final PriceRules priceRules;

	private final RuleStore rules;

	private final PricingReferences references;

	private final RuleWorkflow workflow;

	FarePreviews(PriceRules priceRules, RuleStore rules, PricingReferences references, RuleWorkflow workflow) {
		this.priceRules = priceRules;
		this.rules = rules;
		this.references = references;
		this.workflow = workflow;
	}

	public FarePreview preview(PreviewRequest request) {
		references.requireCategory(request.categoryCode(), "categoryCode");
		RouteDetail route = references.routeWithStops(request.routeId(), "routeId");
		Instant at = request.at() == null ? workflow.now() : request.at().truncatedTo(ChronoUnit.MICROS);
		RuleSet ruleSet = priceRules.inEffect(new Trip(route.id(), String.valueOf(route.directionType()),
				route.originCommunityId(), request.categoryCode(), at));
		if (request.draftFareTableId() != null) {
			ruleSet = ruleSet.withFareTable(priceRules.fareTable(draft(RuleKind.FARE_TABLE, request.draftFareTableId(),
					FareTables.scope(route.id(), request.categoryCode()), "draftFareTableId")));
		}
		if (request.draftDistanceRuleId() != null) {
			ruleSet = ruleSet.withDistanceRule(draft(RuleKind.DISTANCE_RULE, request.draftDistanceRuleId(),
					request.categoryCode(), "draftDistanceRuleId"));
		}

		List<Location> stops = route.locations();
		List<PreviewSection> sections = new ArrayList<>();
		for (int i = 0; i < stops.size(); i++) {
			for (int j = i + 1; j < stops.size(); j++) {
				Location from = stops.get(i);
				Location to = stops.get(j);
				if (from.pickupAllowed() && to.dropoffAllowed()) {
					Price price = price(ruleSet, route, request.categoryCode(), from, to, at);
					sections.add(new PreviewSection(from.placeId(), from.place().nameEn(), to.placeId(),
							to.place().nameEn(), to.offsetM() - from.offsetM(),
							price.fareTableId() == null ? FareSource.DISTANCE_RULE : FareSource.FARE_TABLE,
							view(price)));
				}
			}
		}
		return new FarePreview(route.currentVersion().id(),
				view(price(ruleSet, route, request.categoryCode(), stops.getFirst(), stops.getLast(), at)), sections);
	}

	private static Price price(RuleSet ruleSet, RouteDetail route, String categoryCode, Location from, Location to,
			Instant at) {
		return ruleSet.price(new Section(route.id(), String.valueOf(route.directionType()), route.originCommunityId(),
				categoryCode, from.placeId(), to.placeId(), to.offsetM() - from.offsetM(),
				to.typicalOffsetS() - from.typicalOffsetS(), at), 1)
			.price();
	}

	private Rule draft(RuleKind kind, UUID id, String scope, String field) {
		Rule rule = rules.find(kind, id).orElseThrow(() -> FieldErrors.of(field, "unknown draft"));
		if (!List.of(RuleStatus.DRAFT.name(), RuleStatus.PENDING_APPROVAL.name()).contains(rule.status())) {
			throw FieldErrors.of(field, "must be a draft or waiting for approval");
		}
		if (!rule.scope().equals(scope)) {
			throw FieldErrors.of(field, "belongs to another route or vehicle category");
		}
		return rule;
	}

	private static PreviewPrice view(Price price) {
		return new PreviewPrice(price.farePerSeat(), price.commission(), price.total().minus(price.commission()),
				price.lines().stream().map(line -> new PreviewLine(line.code(), line.amount())).toList());
	}

}
