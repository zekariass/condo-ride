package com.condoride.api.pricing.application;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.function.Function;

import com.condoride.api.platform.money.Money;
import com.condoride.api.platform.web.problem.ApiException;
import com.condoride.api.platform.web.problem.ErrorCode;
import com.condoride.api.platform.web.problem.FieldErrors;
import com.condoride.api.pricing.application.PricingCommands.DistanceRuleInput;
import com.condoride.api.pricing.application.PricingViews.DistanceRule;
import com.condoride.api.pricing.domain.RuleStatus;
import com.condoride.api.pricing.infrastructure.RuleKind;
import com.condoride.api.pricing.infrastructure.RuleStore;
import com.condoride.api.pricing.infrastructure.RuleStore.Rule;
import org.jooq.Field;
import org.jooq.TableField;
import org.jooq.impl.DSL;

import org.springframework.stereotype.Service;

import static com.condoride.jooq.pricing.Tables.DISTANCE_FARE_RULES;

/** The fare by distance and time of each vehicle category, for sections without a fixed fare. */
@Service
public class DistanceRules {

	private final RuleStore rules;

	private final RuleWorkflow workflow;

	private final PricingReferences references;

	DistanceRules(RuleStore rules, RuleWorkflow workflow, PricingReferences references) {
		this.rules = rules;
		this.workflow = workflow;
		this.references = references;
	}

	/** Newest first; {@code null} arguments do not filter. */
	public List<DistanceRule> list(String categoryCode, RuleStatus status) {
		return views(rules.list(RuleKind.DISTANCE_RULE, categoryCode == null ? DSL.noCondition()
				: DISTANCE_FARE_RULES.VEHICLE_CATEGORY_CODE.eq(categoryCode), status, workflow.now()));
	}

	public DistanceRule get(UUID id) {
		return views(List.of(rules.find(RuleKind.DISTANCE_RULE, id)
			.orElseThrow(() -> new ApiException(ErrorCode.NOT_FOUND)))).getFirst();
	}

	/** The scope of a distance rule is its category code. */
	public DistanceRule create(Actor actor, DistanceRuleInput input) {
		validate(input);
		return workflow.create(actor, RuleKind.DISTANCE_RULE, input.categoryCode(), input.effectiveFrom(),
				input.changeNote(), content(input), id -> {
				}, this::get);
	}

	public DistanceRule update(Actor actor, UUID id, DistanceRuleInput input) {
		validate(input);
		return workflow.update(actor, RuleKind.DISTANCE_RULE, id, input.categoryCode(), "categoryCode",
				input.effectiveFrom(), input.changeNote(), content(input), written -> {
				}, this::get);
	}

	public DistanceRule submit(Actor actor, UUID id) {
		return workflow.submit(actor, RuleKind.DISTANCE_RULE, id, rule -> {
		}, this::get);
	}

	public DistanceRule approve(Actor actor, UUID id) {
		return workflow.approve(actor, RuleKind.DISTANCE_RULE, id, this::get);
	}

	public DistanceRule returnToDraft(Actor actor, UUID id, String reason) {
		return workflow.returnToDraft(actor, RuleKind.DISTANCE_RULE, id, reason, this::get);
	}

	private void validate(DistanceRuleInput input) {
		references.requireCategory(input.categoryCode(), "categoryCode");
		FieldErrors errors = new FieldErrors();
		Amounts.check(errors, "base", input.base(), 0);
		Amounts.check(errors, "perKm", input.perKm(), 0);
		Amounts.check(errors, "perMinute", input.perMinute(), 0);
		Amounts.checkFare(errors, "minFare", input.minFare(), input.step());
		Amounts.checkFare(errors, "maxFare", input.maxFare(), input.step());
		if (input.maxFare().amountMinor() < input.minFare().amountMinor()) {
			errors.add("maxFare", "must not be below the minimum fare");
		}
		errors.throwIfAny();
	}

	private static Map<Field<?>, Object> content(DistanceRuleInput input) {
		Map<Field<?>, Object> content = new LinkedHashMap<>();
		content.put(DISTANCE_FARE_RULES.VEHICLE_CATEGORY_CODE, input.categoryCode());
		content.put(DISTANCE_FARE_RULES.BASE_MINOR, input.base().amountMinor());
		content.put(DISTANCE_FARE_RULES.PER_KM_MINOR, input.perKm().amountMinor());
		content.put(DISTANCE_FARE_RULES.PER_MIN_MINOR, input.perMinute().amountMinor());
		content.put(DISTANCE_FARE_RULES.MIN_FARE_MINOR, input.minFare().amountMinor());
		content.put(DISTANCE_FARE_RULES.MAX_FARE_MINOR, input.maxFare().amountMinor());
		content.put(DISTANCE_FARE_RULES.ROUNDING_STEP_MINOR, input.step());
		return content;
	}

	private List<DistanceRule> views(List<Rule> found) {
		Function<UUID, String> staff = references.staffNames(found);
		return found.stream()
			.map(rule -> new DistanceRule(rule.id(), rule.content().get(DISTANCE_FARE_RULES.VEHICLE_CATEGORY_CODE),
					money(rule, DISTANCE_FARE_RULES.BASE_MINOR), money(rule, DISTANCE_FARE_RULES.PER_KM_MINOR),
					money(rule, DISTANCE_FARE_RULES.PER_MIN_MINOR), money(rule, DISTANCE_FARE_RULES.MIN_FARE_MINOR),
					money(rule, DISTANCE_FARE_RULES.MAX_FARE_MINOR),
					rule.content().get(DISTANCE_FARE_RULES.ROUNDING_STEP_MINOR), rule.version(),
					RuleStatus.at(rule.status(), rule.effectiveTo(), workflow.now()), rule.effectiveFrom(),
					rule.effectiveTo(), rule.changeNote(), rule.returnReason(), rule.createdBy(),
					staff.apply(rule.createdBy()), rule.submittedBy(), staff.apply(rule.submittedBy()),
					staff.apply(rule.approvedBy()), rule.createdAt()))
			.toList();
	}

	private static Money money(Rule rule, TableField<?, Long> field) {
		return Money.etb(rule.content().get(field));
	}

}
