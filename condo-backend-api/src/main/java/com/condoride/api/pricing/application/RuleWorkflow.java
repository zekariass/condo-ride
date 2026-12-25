package com.condoride.api.pricing.application;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.function.Consumer;
import java.util.function.Function;

import com.condoride.api.admin.application.AuditTrail;
import com.condoride.api.platform.id.Ids;
import com.condoride.api.platform.web.problem.ApiException;
import com.condoride.api.platform.web.problem.ErrorCode;
import com.condoride.api.platform.web.problem.FieldErrors;
import com.condoride.api.pricing.domain.RuleStatus;
import com.condoride.api.pricing.infrastructure.RuleKind;
import com.condoride.api.pricing.infrastructure.RuleStore;
import com.condoride.api.pricing.infrastructure.RuleStore.Rule;
import org.jooq.Field;

import org.springframework.stereotype.Component;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * The life cycle shared by fare tables, distance rules and commission rules ({@link RuleStatus}). Every step runs in
 * one transaction with its audit rows.
 *
 * <p>Approving takes a lock on the rule's scope first, so approvals of one scope happen one after the other: the new
 * rule takes over from the one in effect at its start and runs until the next one already scheduled. Together the
 * approved rules of a scope never overlap and leave no gap; an exclusion constraint guards the same in the database.
 */
@Component
class RuleWorkflow {

	/** Sanity limit: a later start is almost certainly a typing mistake. */
	private static final Duration MAX_LEAD = Duration.ofDays(366);

	private final RuleStore rules;

	private final AuditTrail audit;

	private final TransactionTemplate tx;

	private final Clock clock;

	RuleWorkflow(RuleStore rules, AuditTrail audit, TransactionTemplate tx, Clock clock) {
		this.rules = rules;
		this.audit = audit;
		this.tx = tx;
		this.clock = clock;
	}

	/** Now, in the microseconds that PostgreSQL stores, so that stored and computed instants compare exactly. */
	Instant now() {
		return clock.instant().truncatedTo(ChronoUnit.MICROS);
	}

	/**
	 * @param effectiveFrom {@code null} = from approval
	 * @param children writes what belongs to the rule in other tables
	 * @param view the response and audit view of a rule
	 */
	<V> V create(Actor actor, RuleKind kind, String scope, Instant effectiveFrom, String changeNote,
			Map<Field<?>, Object> content, Consumer<UUID> children, Function<UUID, V> view) {
		return tx.execute(status -> {
			rules.lockScope(kind, scope);
			Instant now = now();
			UUID id = Ids.newId();
			rules.insert(kind, id, rules.nextVersion(kind, scope), start(effectiveFrom, now), note(changeNote),
					actor.staffId(), now, content);
			children.accept(id);
			V after = view.apply(id);
			audit.record(actor.entry(action(kind, "CREATED"), kind.name(), id).after(after));
			return after;
		});
	}

	/** Replaces the content of a DRAFT. Its scope is fixed, because versions are numbered per scope. */
	<V> V update(Actor actor, RuleKind kind, UUID id, String scope, String scopeField, Instant effectiveFrom,
			String changeNote, Map<Field<?>, Object> content, Consumer<UUID> children, Function<UUID, V> view) {
		return tx.execute(status -> {
			Rule rule = lock(kind, id, RuleStatus.DRAFT);
			if (!rule.scope().equals(scope)) {
				throw FieldErrors.of(scopeField, "what a draft applies to cannot change; create a new draft");
			}
			V before = view.apply(id);
			rules.updateDraft(kind, rule, start(effectiveFrom, now()), note(changeNote), actor.staffId(), content);
			children.accept(id);
			V after = view.apply(id);
			audit.record(actor.entry(action(kind, "UPDATED"), kind.name(), id).before(before).after(after));
			return after;
		});
	}

	/** @param check throws when the content is no longer valid */
	<V> V submit(Actor actor, RuleKind kind, UUID id, Consumer<Rule> check, Function<UUID, V> view) {
		return tx.execute(status -> {
			Rule rule = lock(kind, id, RuleStatus.DRAFT);
			check.accept(rule);
			V before = view.apply(id);
			rules.submit(kind, rule, actor.staffId(), now());
			V after = view.apply(id);
			audit.record(actor.entry(action(kind, "SUBMITTED"), kind.name(), id).before(before).after(after));
			return after;
		});
	}

	<V> V returnToDraft(Actor actor, RuleKind kind, UUID id, String reason, Function<UUID, V> view) {
		return tx.execute(status -> {
			Rule rule = lock(kind, id, RuleStatus.PENDING_APPROVAL);
			requireOther(actor, rule);
			V before = view.apply(id);
			rules.returnToDraft(kind, id, reason.strip());
			V after = view.apply(id);
			audit.record(actor.entry(action(kind, "RETURNED"), kind.name(), id)
				.before(before)
				.after(after)
				.reason(reason.strip()));
			return after;
		});
	}

	<V> V approve(Actor actor, RuleKind kind, UUID id, Function<UUID, V> view) {
		return tx.execute(status -> {
			String scope = rules.find(kind, id).orElseThrow(() -> new ApiException(ErrorCode.NOT_FOUND)).scope();
			rules.lockScope(kind, scope);
			Rule rule = lock(kind, id, RuleStatus.PENDING_APPROVAL);
			requireOther(actor, rule);

			// Read under the lock, and never before an earlier approval, even when another server's clock is ahead.
			Instant now = latest(now(), rules.latestApproval(kind, scope).orElse(Instant.EPOCH));
			Instant from = latest(rule.effectiveFrom(), now);
			Instant to = rules.nextStart(kind, scope, from).orElse(null);

			V before = view.apply(id);
			Rule replaced = rules.inEffect(kind, List.of(scope), from).get(scope);
			if (replaced != null) {
				V replacedBefore = view.apply(replaced.id());
				boolean over = !from.isAfter(now) || from.equals(replaced.effectiveFrom());
				rules.end(kind, replaced.id(), from, over ? RuleStatus.RETIRED : RuleStatus.ACTIVE);
				audit.record(actor.entry(action(kind, "REPLACED"), kind.name(), replaced.id())
					.before(replacedBefore)
					.after(view.apply(replaced.id()))
					.reason("Replaced by " + id));
			}
			rules.activate(kind, id, from, to, actor.staffId(), now);
			V after = view.apply(id);
			audit.record(actor.entry(action(kind, "APPROVED"), kind.name(), id).before(before).after(after));
			return after;
		});
	}

	private Rule lock(RuleKind kind, UUID id, RuleStatus required) {
		Rule rule = rules.lock(kind, id).orElseThrow(() -> new ApiException(ErrorCode.NOT_FOUND));
		if (!required.name().equals(rule.status())) {
			throw new ApiException(ErrorCode.INVALID_STATE, required == RuleStatus.DRAFT ? "problem.pricing.notDraft"
					: "problem.pricing.notPending");
		}
		return rule;
	}

	/** Separation of duties: nobody decides on a rule they created, edited or submitted, whatever roles they hold. */
	private static void requireOther(Actor actor, Rule rule) {
		if (actor.staffId() != null && rule.contributors().contains(actor.staffId())) {
			throw new ApiException(ErrorCode.FORBIDDEN, "problem.pricing.ownRule");
		}
	}

	private static Instant start(Instant requested, Instant now) {
		if (requested == null) {
			return now;
		}
		if (requested.isAfter(now.plus(MAX_LEAD))) {
			throw FieldErrors.of("effectiveFrom", "must be within the next " + MAX_LEAD.toDays() + " days");
		}
		// A past start means "from approval"; storing now keeps absurd dates out of the database.
		return latest(requested.truncatedTo(ChronoUnit.MICROS), now);
	}

	private static Instant latest(Instant a, Instant b) {
		return a.isAfter(b) ? a : b;
	}

	private static String note(String changeNote) {
		return changeNote == null || changeNote.isBlank() ? null : changeNote.strip();
	}

	private static String action(RuleKind kind, String step) {
		return "PRICING_" + kind.name() + "_" + step;
	}

}
