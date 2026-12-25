package com.condoride.api.pricing.application;

import java.util.Comparator;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.function.Consumer;
import java.util.function.Function;
import java.util.stream.Collectors;
import java.util.stream.Stream;

import com.condoride.api.geo.application.PlaceService;
import com.condoride.api.geo.application.RouteViews.Location;
import com.condoride.api.platform.money.Money;
import com.condoride.api.platform.web.problem.ApiException;
import com.condoride.api.platform.web.problem.ErrorCode;
import com.condoride.api.platform.web.problem.FieldErrors;
import com.condoride.api.pricing.application.PricingCommands.FareTableEntryInput;
import com.condoride.api.pricing.application.PricingCommands.FareTableInput;
import com.condoride.api.pricing.application.PricingViews.FareTable;
import com.condoride.api.pricing.application.PricingViews.FareTableEntry;
import com.condoride.api.pricing.domain.RuleStatus;
import com.condoride.api.pricing.infrastructure.RuleKind;
import com.condoride.api.pricing.infrastructure.RuleStore;
import com.condoride.api.pricing.infrastructure.RuleStore.Rule;
import com.condoride.jooq.pricing.tables.records.FareTableEntriesRecord;
import org.jooq.Condition;
import org.jooq.Field;
import org.jooq.impl.DSL;

import org.springframework.stereotype.Service;

import static com.condoride.jooq.pricing.Tables.FARE_TABLES;

/**
 * Fixed fares per route, vehicle category and section. A pair without an entry is priced by the distance rule, so a
 * table without entries hands the whole route back to it.
 */
@Service
public class FareTables {

	private final RuleStore rules;

	private final RuleWorkflow workflow;

	private final PricingReferences references;

	private final PlaceService places;

	FareTables(RuleStore rules, RuleWorkflow workflow, PricingReferences references, PlaceService places) {
		this.rules = rules;
		this.workflow = workflow;
		this.references = references;
		this.places = places;
	}

	/** Newest first; {@code null} arguments do not filter. */
	public List<FareTable> list(UUID routeId, String categoryCode, RuleStatus status) {
		Condition filter = DSL.noCondition();
		if (routeId != null) {
			filter = filter.and(FARE_TABLES.ROUTE_ID.eq(routeId));
		}
		if (categoryCode != null) {
			filter = filter.and(FARE_TABLES.VEHICLE_CATEGORY_CODE.eq(categoryCode));
		}
		return views(rules.list(RuleKind.FARE_TABLE, filter, status, workflow.now()));
	}

	public FareTable get(UUID id) {
		return views(List.of(rules.find(RuleKind.FARE_TABLE, id)
			.orElseThrow(() -> new ApiException(ErrorCode.NOT_FOUND)))).getFirst();
	}

	public FareTable create(Actor actor, FareTableInput input) {
		validate(input);
		return workflow.create(actor, RuleKind.FARE_TABLE, scope(input.routeId(), input.categoryCode()),
				input.effectiveFrom(), input.changeNote(), content(input), entries(input), this::get);
	}

	public FareTable update(Actor actor, UUID id, FareTableInput input) {
		validate(input);
		return workflow.update(actor, RuleKind.FARE_TABLE, id, scope(input.routeId(), input.categoryCode()), "routeId",
				input.effectiveFrom(), input.changeNote(), content(input), entries(input), this::get);
	}

	/** Checks the entries again: the route may have a new version since the draft was saved. */
	public FareTable submit(Actor actor, UUID id) {
		Consumer<Rule> check = rule -> {
			List<FareTableEntryInput> entries = entriesOf(rule).stream()
				.map(entry -> new FareTableEntryInput(entry.getFromPlaceId(), entry.getToPlaceId(),
						Money.etb(entry.getFarePerSeatMinor())))
				.toList();
			validate(new FareTableInput(rule.content().get(FARE_TABLES.ROUTE_ID),
					rule.content().get(FARE_TABLES.VEHICLE_CATEGORY_CODE), null,
					rule.content().get(FARE_TABLES.ROUNDING_STEP_MINOR), null, entries));
		};
		return workflow.submit(actor, RuleKind.FARE_TABLE, id, check, this::get);
	}

	public FareTable approve(Actor actor, UUID id) {
		return workflow.approve(actor, RuleKind.FARE_TABLE, id, this::get);
	}

	public FareTable returnToDraft(Actor actor, UUID id, String reason) {
		return workflow.returnToDraft(actor, RuleKind.FARE_TABLE, id, reason, this::get);
	}

	/** Must equal the generated column {@code fare_tables.scope}. */
	static String scope(UUID routeId, String categoryCode) {
		return routeId + ":" + categoryCode;
	}

	private void validate(FareTableInput input) {
		references.requireCategory(input.categoryCode(), "categoryCode");
		Map<UUID, Location> stops = references.routeWithStops(input.routeId(), "routeId")
			.locations()
			.stream()
			.collect(Collectors.toMap(Location::placeId, Function.identity()));
		FieldErrors errors = new FieldErrors();
		Set<List<UUID>> seen = new HashSet<>();
		for (int i = 0; i < input.entries().size(); i++) {
			FareTableEntryInput entry = input.entries().get(i);
			String field = "entries[" + i + "]";
			Location from = stops.get(entry.fromPlaceId());
			Location to = stops.get(entry.toPlaceId());
			if (from == null) {
				errors.add(field + ".fromPlaceId", "not a stop of the route's current version");
			}
			else if (!from.pickupAllowed()) {
				errors.add(field + ".fromPlaceId", "the route does not allow pickup here");
			}
			if (to == null) {
				errors.add(field + ".toPlaceId", "not a stop of the route's current version");
			}
			else if (!to.dropoffAllowed()) {
				errors.add(field + ".toPlaceId", "the route does not allow drop-off here");
			}
			if (from != null && to != null && from.seq() >= to.seq()) {
				errors.add(field, "the drop-off must come after the pickup");
			}
			if (!seen.add(List.of(entry.fromPlaceId(), entry.toPlaceId()))) {
				errors.add(field, "repeated pair");
			}
			Amounts.checkFare(errors, field + ".farePerSeat", entry.farePerSeat(), input.step());
		}
		errors.throwIfAny();
	}

	private static Map<Field<?>, Object> content(FareTableInput input) {
		Map<Field<?>, Object> content = new LinkedHashMap<>();
		content.put(FARE_TABLES.ROUTE_ID, input.routeId());
		content.put(FARE_TABLES.VEHICLE_CATEGORY_CODE, input.categoryCode());
		content.put(FARE_TABLES.ROUNDING_STEP_MINOR, input.step());
		return content;
	}

	private Consumer<UUID> entries(FareTableInput input) {
		return id -> rules.replaceEntries(id, input.entries()
			.stream()
			.map(entry -> new FareTableEntriesRecord(id, entry.fromPlaceId(), entry.toPlaceId(),
					entry.farePerSeat().amountMinor()))
			.toList());
	}

	private List<FareTableEntriesRecord> entriesOf(Rule rule) {
		return rules.entries(List.of(rule.id())).getOrDefault(rule.id(), List.of());
	}

	private List<FareTable> views(List<Rule> found) {
		if (found.isEmpty()) {
			return List.of();
		}
		Map<UUID, List<FareTableEntriesRecord>> entries = rules.entries(found.stream().map(Rule::id).toList());
		Map<UUID, String> placeNames = places.namesEn(entries.values()
			.stream()
			.flatMap(List::stream)
			.flatMap(entry -> Stream.of(entry.getFromPlaceId(), entry.getToPlaceId()))
			.collect(Collectors.toSet()));
		Map<UUID, String> routeCodes = references.routeCodes();
		Function<UUID, String> staff = references.staffNames(found);
		return found.stream().map(rule -> {
			UUID routeId = rule.content().get(FARE_TABLES.ROUTE_ID);
			// By place name: a stop may have left the route since, so there is no route order for every entry.
			List<FareTableEntry> rows = entries.getOrDefault(rule.id(), List.of())
				.stream()
				.map(entry -> new FareTableEntry(entry.getFromPlaceId(), placeNames.get(entry.getFromPlaceId()),
						entry.getToPlaceId(), placeNames.get(entry.getToPlaceId()),
						Money.etb(entry.getFarePerSeatMinor())))
				.sorted(Comparator.comparing(FareTableEntry::fromNameEn)
					.thenComparing(FareTableEntry::toNameEn)
					.thenComparing(FareTableEntry::toPlaceId))
				.toList();
			return new FareTable(rule.id(), routeId, routeCodes.get(routeId),
					rule.content().get(FARE_TABLES.VEHICLE_CATEGORY_CODE), rule.version(),
					RuleStatus.at(rule.status(), rule.effectiveTo(), workflow.now()), rule.effectiveFrom(),
					rule.effectiveTo(), rule.content().get(FARE_TABLES.ROUNDING_STEP_MINOR), rule.changeNote(),
					rule.returnReason(), rule.createdBy(), staff.apply(rule.createdBy()), rule.submittedBy(),
					staff.apply(rule.submittedBy()), staff.apply(rule.approvedBy()), rule.createdAt(), rows);
		}).toList();
	}

}
