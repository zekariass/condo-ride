package com.condoride.api.pricing.infrastructure;

import java.time.Instant;
import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;
import java.util.stream.Stream;

import com.condoride.api.pricing.domain.DirectionalRule;
import com.condoride.api.pricing.domain.FareCalculator.Adjustment;
import com.condoride.api.pricing.domain.RuleStatus;
import com.condoride.jooq.pricing.tables.records.FareTableEntriesRecord;
import org.jooq.Condition;
import org.jooq.DSLContext;
import org.jooq.Field;
import org.jooq.Record;
import org.jooq.impl.DSL;

import org.springframework.stereotype.Repository;

import static com.condoride.jooq.pricing.Tables.DIRECTIONAL_PRICING_RULES;
import static com.condoride.jooq.pricing.Tables.FARE_TABLE_ENTRIES;

/** Pricing rules of every {@link RuleKind}, fare table entries and directional rules. */
@Repository
public class RuleStore {

	private static final List<String> APPROVED = List.of(RuleStatus.ACTIVE.name(), RuleStatus.RETIRED.name());

	private final DSLContext db;

	RuleStore(DSLContext db) {
		this.db = db;
	}

	// ---------------------------------------------------------------------------------------------- reads

	public Optional<Rule> find(RuleKind kind, UUID id) {
		return db.selectFrom(kind.table).where(kind.id.eq(id)).fetchOptional(row -> rule(kind, row));
	}

	/**
	 * Newest first.
	 *
	 * @param status as shown at {@code now} (see {@link RuleStatus#at}); {@code null} for all
	 */
	public List<Rule> list(RuleKind kind, Condition filter, RuleStatus status, Instant now) {
		Condition ended = kind.effectiveTo.isNotNull().and(kind.effectiveTo.le(now));
		Condition matches = switch (status) {
			case null -> DSL.noCondition();
			case DRAFT, PENDING_APPROVAL -> kind.status.eq(status.name());
			case ACTIVE -> kind.status.eq(status.name()).andNot(ended);
			case RETIRED -> kind.status.eq(status.name()).or(kind.status.eq(RuleStatus.ACTIVE.name()).and(ended));
		};
		return db.selectFrom(kind.table)
			.where(filter)
			.and(matches)
			.orderBy(kind.createdAt.desc(), kind.id.desc())
			.fetch(row -> rule(kind, row));
	}

	/** The rules of these scopes in effect at {@code at}, by scope: effectiveFrom ≤ at &lt; effectiveTo. */
	public Map<String, Rule> inEffect(RuleKind kind, Collection<String> scopes, Instant at) {
		return db.selectFrom(kind.table)
			.where(kind.scope.in(scopes))
			.and(kind.status.in(APPROVED))
			.and(kind.effectiveFrom.le(at))
			.and(kind.effectiveTo.isNull().or(kind.effectiveTo.gt(at)))
			.fetch(row -> rule(kind, row))
			.stream()
			.collect(Collectors.toMap(Rule::scope, rule -> rule));
	}

	/** The rules of these scopes in effect at some moment from {@code first} to {@code last}. */
	public List<Rule> inEffectBetween(RuleKind kind, Collection<String> scopes, Instant first, Instant last) {
		return db.selectFrom(kind.table)
			.where(kind.scope.in(scopes))
			.and(kind.status.in(APPROVED))
			.and(kind.effectiveFrom.le(last))
			.and(kind.effectiveTo.isNull().or(kind.effectiveTo.gt(first)))
			.fetch(row -> rule(kind, row));
	}

	public Map<UUID, List<FareTableEntriesRecord>> entries(Collection<UUID> fareTableIds) {
		return db.selectFrom(FARE_TABLE_ENTRIES)
			.where(FARE_TABLE_ENTRIES.FARE_TABLE_ID.in(fareTableIds))
			.fetch()
			.stream()
			.collect(Collectors.groupingBy(FareTableEntriesRecord::getFareTableId));
	}

	/** Every approved directional rule in effect at some moment from {@code first} to {@code last}. */
	public List<DirectionalPeriod> directionalRulesBetween(Instant first, Instant last) {
		var r = DIRECTIONAL_PRICING_RULES;
		return db.selectFrom(r)
			.where(r.STATUS.in(APPROVED))
			.and(r.EFFECTIVE_FROM.le(last))
			.and(r.EFFECTIVE_TO.isNull().or(r.EFFECTIVE_TO.gt(first)))
			.fetch(row -> new DirectionalPeriod(new DirectionalRule(row.getId(), row.getRouteId(), row.getDirectionType(),
					row.getCommunityId(), row.getVehicleCategoryCode(),
					row.getDaysOfWeek() == null ? null : row.getDaysOfWeek().intValue(), row.getStartTime(),
					row.getEndTime(), new Adjustment(row.getAdjustmentBps(), row.getFixedAdjustmentMinor(),
							row.getMinFareMinor(), row.getMaxFareMinor()),
					row.getPriority(), row.getEffectiveFrom()), row.getEffectiveTo()));
	}

	// ---------------------------------------------------------------------------------------------- changes

	/** Serialises new versions and approvals of one scope until the end of the transaction. Take it before row locks. */
	public void lockScope(RuleKind kind, String scope) {
		db.execute("SELECT pg_advisory_xact_lock(hashtextextended(?, 0))", "pricing:" + kind.name() + ":" + scope);
	}

	public Optional<Rule> lock(RuleKind kind, UUID id) {
		return db.selectFrom(kind.table).where(kind.id.eq(id)).forUpdate().fetchOptional(row -> rule(kind, row));
	}

	public int nextVersion(RuleKind kind, String scope) {
		return db.select(DSL.coalesce(DSL.max(kind.version), 0).plus(1))
			.from(kind.table)
			.where(kind.scope.eq(scope))
			.fetchSingle(0, Integer.class);
	}

	/** @param staffId {@code null} for the system */
	public void insert(RuleKind kind, UUID id, int version, Instant effectiveFrom, String changeNote, UUID staffId,
			Instant now, Map<Field<?>, Object> content) {
		db.insertInto(kind.table)
			.set(kind.id, id)
			.set(kind.version, version)
			.set(kind.status, RuleStatus.DRAFT.name())
			.set(kind.effectiveFrom, effectiveFrom)
			.set(kind.changeNote, changeNote)
			.set(kind.createdBy, staffId)
			.set(kind.contributorIds, staffId == null ? new UUID[0] : new UUID[] { staffId })
			.set(kind.createdAt, now)
			.set(content)
			.execute();
	}

	public void updateDraft(RuleKind kind, Rule rule, Instant effectiveFrom, String changeNote, UUID staffId,
			Map<Field<?>, Object> content) {
		db.update(kind.table)
			.set(kind.effectiveFrom, effectiveFrom)
			.set(kind.changeNote, changeNote)
			.set(kind.contributorIds, rule.contributorsWith(staffId))
			.set(content)
			.where(kind.id.eq(rule.id()))
			.execute();
	}

	public void submit(RuleKind kind, Rule rule, UUID staffId, Instant now) {
		db.update(kind.table)
			.set(kind.status, RuleStatus.PENDING_APPROVAL.name())
			.set(kind.submittedBy, staffId)
			.set(kind.submittedAt, now)
			.set(kind.contributorIds, rule.contributorsWith(staffId))
			.setNull(kind.returnReason)
			.where(kind.id.eq(rule.id()))
			.execute();
	}

	/** Back to DRAFT. The contributors stay: they can never approve this rule. */
	public void returnToDraft(RuleKind kind, UUID id, String reason) {
		db.update(kind.table)
			.set(kind.status, RuleStatus.DRAFT.name())
			.set(kind.returnReason, reason)
			.setNull(kind.submittedBy)
			.setNull(kind.submittedAt)
			.where(kind.id.eq(id))
			.execute();
	}

	public Optional<Instant> latestApproval(RuleKind kind, String scope) {
		return Optional.ofNullable(db.select(DSL.max(kind.approvedAt))
			.from(kind.table)
			.where(kind.scope.eq(scope))
			.fetchSingle(0, Instant.class));
	}

	/** When the next approved rule of the scope starts, if one is scheduled after {@code after}. */
	public Optional<Instant> nextStart(RuleKind kind, String scope, Instant after) {
		return Optional.ofNullable(db.select(DSL.min(kind.effectiveFrom))
			.from(kind.table)
			.where(kind.scope.eq(scope))
			.and(kind.status.in(APPROVED))
			.and(kind.effectiveFrom.gt(after))
			.and(kind.effectiveTo.isNull().or(kind.effectiveTo.gt(kind.effectiveFrom)))
			.fetchSingle(0, Instant.class));
	}

	public void end(RuleKind kind, UUID id, Instant effectiveTo, RuleStatus status) {
		db.update(kind.table)
			.set(kind.effectiveTo, effectiveTo)
			.set(kind.status, status.name())
			.where(kind.id.eq(id))
			.execute();
	}

	public void activate(RuleKind kind, UUID id, Instant effectiveFrom, Instant effectiveTo, UUID staffId,
			Instant now) {
		db.update(kind.table)
			.set(kind.status, RuleStatus.ACTIVE.name())
			.set(kind.effectiveFrom, effectiveFrom)
			.set(kind.effectiveTo, effectiveTo)
			.set(kind.approvedBy, staffId)
			.set(kind.approvedAt, now)
			.where(kind.id.eq(id))
			.execute();
	}

	public void replaceEntries(UUID fareTableId, List<FareTableEntriesRecord> entries) {
		db.deleteFrom(FARE_TABLE_ENTRIES).where(FARE_TABLE_ENTRIES.FARE_TABLE_ID.eq(fareTableId)).execute();
		if (!entries.isEmpty()) {
			db.batchInsert(entries).execute();
		}
	}

	private static Rule rule(RuleKind kind, Record row) {
		return new Rule(row.get(kind.id), row.get(kind.scope), row.get(kind.version), row.get(kind.status),
				row.get(kind.effectiveFrom), row.get(kind.effectiveTo), row.get(kind.changeNote),
				row.get(kind.returnReason), row.get(kind.createdBy), row.get(kind.submittedBy),
				row.get(kind.approvedBy), Set.of(row.get(kind.contributorIds)), row.get(kind.createdAt), row);
	}

	private static boolean contains(Instant from, Instant to, Instant at) {
		return !from.isAfter(at) && (to == null || to.isAfter(at));
	}

	/** @param effectiveTo {@code null} while no end is known */
	public record DirectionalPeriod(DirectionalRule rule, Instant effectiveTo) {

		public boolean contains(Instant at) {
			return RuleStore.contains(rule.effectiveFrom(), effectiveTo, at);
		}

	}

	/**
	 * The life-cycle columns of a rule.
	 *
	 * @param contributors everyone who created, edited or submitted it
	 * @param content the whole row, for the columns of its kind
	 */
	public record Rule(UUID id, String scope, int version, String status, Instant effectiveFrom, Instant effectiveTo,
			String changeNote, String returnReason, UUID createdBy, UUID submittedBy, UUID approvedBy,
			Set<UUID> contributors, Instant createdAt, Record content) {

		/** Going by the period only: effectiveFrom ≤ at &lt; effectiveTo. */
		public boolean inEffectAt(Instant at) {
			return contains(effectiveFrom, effectiveTo, at);
		}

		private UUID[] contributorsWith(UUID staffId) {
			return Stream.concat(contributors.stream(), Stream.ofNullable(staffId)).distinct().toArray(UUID[]::new);
		}

	}

}
