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
import com.condoride.api.pricing.application.PricingCommands.CommissionRuleInput;
import com.condoride.api.pricing.application.PricingCommands.ScopeType;
import com.condoride.api.pricing.application.PricingViews.CommissionRule;
import com.condoride.api.pricing.domain.RuleStatus;
import com.condoride.api.pricing.infrastructure.RuleKind;
import com.condoride.api.pricing.infrastructure.RuleStore;
import com.condoride.api.pricing.infrastructure.RuleStore.Rule;
import org.jooq.Field;
import org.jooq.impl.DSL;

import org.springframework.stereotype.Service;

import static com.condoride.jooq.pricing.Tables.COMMISSION_RULES;

/** The platform's share of the driver's fare: for everything, one vehicle category or one route. */
@Service
public class CommissionRules {

	private final RuleStore rules;

	private final RuleWorkflow workflow;

	private final PricingReferences references;

	CommissionRules(RuleStore rules, RuleWorkflow workflow, PricingReferences references) {
		this.rules = rules;
		this.workflow = workflow;
		this.references = references;
	}

	/** Newest first. */
	public List<CommissionRule> list() {
		return views(rules.list(RuleKind.COMMISSION_RULE, DSL.noCondition(), null, workflow.now()));
	}

	public CommissionRule get(UUID id) {
		return views(List.of(rules.find(RuleKind.COMMISSION_RULE, id)
			.orElseThrow(() -> new ApiException(ErrorCode.NOT_FOUND)))).getFirst();
	}

	public CommissionRule create(Actor actor, CommissionRuleInput input) {
		String scopeRef = validate(input);
		return workflow.create(actor, RuleKind.COMMISSION_RULE, scope(input.scopeType(), scopeRef),
				input.effectiveFrom(), input.changeNote(), content(input, scopeRef), id -> {
				}, this::get);
	}

	public CommissionRule update(Actor actor, UUID id, CommissionRuleInput input) {
		String scopeRef = validate(input);
		return workflow.update(actor, RuleKind.COMMISSION_RULE, id, scope(input.scopeType(), scopeRef), "scopeRef",
				input.effectiveFrom(), input.changeNote(), content(input, scopeRef), written -> {
				}, this::get);
	}

	public CommissionRule submit(Actor actor, UUID id) {
		return workflow.submit(actor, RuleKind.COMMISSION_RULE, id, rule -> {
		}, this::get);
	}

	public CommissionRule approve(Actor actor, UUID id) {
		return workflow.approve(actor, RuleKind.COMMISSION_RULE, id, this::get);
	}

	public CommissionRule returnToDraft(Actor actor, UUID id, String reason) {
		return workflow.returnToDraft(actor, RuleKind.COMMISSION_RULE, id, reason, this::get);
	}

	/** Must equal the generated column {@code commission_rules.scope}. */
	static String scope(ScopeType type, String ref) {
		return type.name() + ":" + (ref == null ? "" : ref);
	}

	/** Returns the scope reference in the form it is stored in. */
	private String validate(CommissionRuleInput input) {
		if (input.fixed() != null) {
			FieldErrors errors = new FieldErrors();
			Amounts.check(errors, "fixed", input.fixed(), 0);
			errors.throwIfAny();
		}
		String ref = input.scopeRef() == null || input.scopeRef().isBlank() ? null : input.scopeRef().strip();
		if ((input.scopeType() == ScopeType.GLOBAL) != (ref == null)) {
			throw FieldErrors.of("scopeRef",
					ref == null ? "a category code or route id is required" : "must be absent for a GLOBAL rule");
		}
		return switch (input.scopeType()) {
			case GLOBAL -> null;
			case CATEGORY -> {
				references.requireCategory(ref, "scopeRef");
				yield ref;
			}
			case ROUTE -> references.route(routeId(ref), "scopeRef").id().toString();
		};
	}

	private static UUID routeId(String ref) {
		try {
			return UUID.fromString(ref);
		}
		catch (IllegalArgumentException ex) {
			throw FieldErrors.of("scopeRef", "must be a route id");
		}
	}

	private static Map<Field<?>, Object> content(CommissionRuleInput input, String scopeRef) {
		Map<Field<?>, Object> content = new LinkedHashMap<>();
		content.put(COMMISSION_RULES.SCOPE_TYPE, input.scopeType().name());
		content.put(COMMISSION_RULES.SCOPE_REF, scopeRef);
		content.put(COMMISSION_RULES.RATE_BPS, input.rateBps());
		content.put(COMMISSION_RULES.FIXED_MINOR, input.fixed() == null ? 0L : input.fixed().amountMinor());
		return content;
	}

	private List<CommissionRule> views(List<Rule> found) {
		Function<UUID, String> staff = references.staffNames(found);
		return found.stream().map(rule -> {
			long fixed = rule.content().get(COMMISSION_RULES.FIXED_MINOR);
			return new CommissionRule(rule.id(), ScopeType.valueOf(rule.content().get(COMMISSION_RULES.SCOPE_TYPE)),
					rule.content().get(COMMISSION_RULES.SCOPE_REF), rule.content().get(COMMISSION_RULES.RATE_BPS),
					fixed == 0 ? null : Money.etb(fixed), rule.version(),
					RuleStatus.at(rule.status(), rule.effectiveTo(), workflow.now()), rule.effectiveFrom(),
					rule.effectiveTo(), rule.changeNote(), rule.returnReason(), rule.createdBy(),
					staff.apply(rule.createdBy()), rule.submittedBy(), staff.apply(rule.submittedBy()),
					staff.apply(rule.approvedBy()), rule.createdAt());
		}).toList();
	}

}
