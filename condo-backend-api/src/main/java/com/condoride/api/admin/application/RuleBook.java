package com.condoride.api.admin.application;

import java.time.Clock;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;
import java.util.function.Function;
import java.util.stream.Collectors;

import com.condoride.api.admin.application.ApprovalViews.StaffReference;
import com.condoride.api.admin.application.Rule.Field;
import com.condoride.api.admin.application.Rule.Unit;
import com.condoride.api.admin.infrastructure.PolicyStore;
import com.condoride.api.platform.id.Ids;
import com.condoride.api.platform.web.problem.ApiException;
import com.condoride.api.platform.web.problem.ErrorCode;
import com.condoride.api.platform.web.problem.FieldErrors;
import com.condoride.jooq.admin.tables.records.PolicySettingsRecord;
import io.swagger.v3.oas.annotations.media.Schema;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** The rules that the modules declare, and their changes (API specification §2.9.14). */
@Service
public class RuleBook implements Rules {

	private static final int VERSIONS_SHOWN = 50;

	private final Map<String, Rule> rules;

	private final PolicyStore store;

	private final StaffNames staffNames;

	private final AuditTrail audit;

	private final Clock clock;

	RuleBook(List<Rule> rules, PolicyStore store, StaffNames staffNames, AuditTrail audit, Clock clock) {
		this.rules = rules.stream()
			.sorted((one, other) -> one.key().compareTo(other.key()))
			.collect(Collectors.toMap(Rule::key, Function.identity(), (one, other) -> {
				throw new IllegalStateException("declared twice: " + one.key());
			}, LinkedHashMap::new));
		this.store = store;
		this.staffNames = staffNames;
		this.audit = audit;
		this.clock = clock;
	}

	@Override
	public Values current(String key) {
		Rule rule = rules.get(key);
		if (rule == null) {
			throw new IllegalArgumentException("no such rule: " + key);
		}
		return values(rule, store.newest(key).orElse(null));
	}

	@Transactional(readOnly = true)
	public List<RuleView> list() {
		Map<String, PolicySettingsRecord> newest = store.newest();
		Map<UUID, String> names = names(newest.values());
		return rules.values().stream().map(rule -> view(rule, newest.get(rule.key()), names)).toList();
	}

	/** Newest first. The usual values, which counted before the first change, are not among them. */
	@Transactional(readOnly = true)
	public List<RuleVersion> versions(String key) {
		require(key);
		List<PolicySettingsRecord> rows = store.versions(key, VERSIONS_SHOWN);
		Map<UUID, String> names = names(rows);
		return rows.stream()
			.map(row -> new RuleVersion(row.getVersion(), store.values(row), row.getReason(), changedBy(row, names),
					row.getCreatedAt()))
			.toList();
	}

	/** @param version the one that the caller saw: a change made meanwhile is not overwritten */
	@Transactional
	public RuleView change(UUID staffId, String key, int version, Map<String, Integer> wanted, String reason) {
		Rule rule = require(key);
		PolicySettingsRecord last = store.newest(key).orElse(null);
		Values before = values(rule, last);
		if (before.version() != version) {
			throw changedMeanwhile();
		}
		Map<String, Integer> after = checked(rule, wanted);
		if (after.equals(before.byName())) {
			throw FieldErrors.of("values", "nothing is different");
		}
		Instant now = clock.instant().truncatedTo(ChronoUnit.MICROS);
		PolicySettingsRecord row = new PolicySettingsRecord().setId(Ids.newId())
			.setKey(key)
			.setVersion(Math.max(version, rule.usualVersion()) + 1)
			.setValue(store.toJson(after))
			.setReason(reason)
			.setCreatedBy(staffId)
			.setCreatedAt(now);
		if (!store.insert(row)) {
			throw changedMeanwhile();
		}
		audit.record(AuditEntry.staff(staffId, "RULES_CHANGED", "RULES", key)
			.before(before.byName())
			.after(after)
			.reason(reason));
		return view(rule, row, names(List.of(row)));
	}

	private static Map<String, Integer> checked(Rule rule, Map<String, Integer> wanted) {
		FieldErrors errors = new FieldErrors();
		Map<String, Integer> values = new LinkedHashMap<>();
		for (Field field : rule.fields()) {
			Integer value = wanted.get(field.name());
			if (value == null || value < field.min() || value > field.max()) {
				errors.add("values." + field.name(),
						"must be a whole number between %d and %d".formatted(field.min(), field.max()));
			}
			values.put(field.name(), value);
		}
		wanted.keySet()
			.stream()
			.filter(name -> !values.containsKey(name))
			.forEach(name -> errors.add("values", "unknown field"));
		errors.throwIfAny();
		return values;
	}

	/** A field that a release added has its usual value; one whose limits a release moved stays within them. */
	private Values values(Rule rule, PolicySettingsRecord row) {
		Map<String, Integer> stored = row == null ? Map.of() : store.values(row);
		Map<String, Integer> values = new LinkedHashMap<>();
		rule.fields()
			.forEach(field -> values.put(field.name(),
					Math.clamp(stored.getOrDefault(field.name(), field.usual()), field.min(), field.max())));
		return new Values(row == null ? rule.usualVersion() : row.getVersion(), values);
	}

	private RuleView view(Rule rule, PolicySettingsRecord row, Map<UUID, String> names) {
		Values values = values(rule, row);
		return new RuleView(rule.key(), values.version(), rule.fields()
			.stream()
			.map(field -> new RuleValue(field.name(), field.unit(), values.get(field.name()), field.usual(), field.min(),
					field.max()))
			.toList(), row == null ? null : changedBy(row, names), row == null ? null : row.getCreatedAt(),
				row == null ? null : row.getReason());
	}

	private Rule require(String key) {
		Rule rule = rules.get(key);
		if (rule == null) {
			throw new ApiException(ErrorCode.NOT_FOUND);
		}
		return rule;
	}

	private Map<UUID, String> names(Collection<PolicySettingsRecord> rows) {
		return staffNames.fullNames(rows.stream()
			.map(PolicySettingsRecord::getCreatedBy)
			.filter(Objects::nonNull)
			.collect(Collectors.toSet()));
	}

	private static StaffReference changedBy(PolicySettingsRecord row, Map<UUID, String> names) {
		return new StaffReference(row.getCreatedBy(), names.getOrDefault(row.getCreatedBy(), ""));
	}

	private static ApiException changedMeanwhile() {
		return new ApiException(ErrorCode.INVALID_STATE, "problem.admin.changedMeanwhile");
	}

	/** @param changedBy absent, like the two after it, while the usual values count */
	@Schema(name = "Rule")
	public record RuleView(
			@Schema(description = "cancellation, waiting, booking_times, joining or ranking; more can follow") String key,
			int version, List<RuleValue> values, @Schema(nullable = true) StaffReference changedBy,
			@Schema(types = { "string", "null" }, format = "date-time") Instant changedAt,
			@Schema(types = { "string", "null" }) String reason) {
	}

	/** @param usual the value of the release; {@code min} and {@code max} are what a change may set */
	@Schema(name = "RuleValue")
	public record RuleValue(String name, Unit unit, int value, int usual, int min, int max) {
	}

	@Schema(name = "RuleVersion")
	public record RuleVersion(int version, Map<String, Integer> values, String reason, StaffReference changedBy,
			Instant changedAt) {
	}

}
