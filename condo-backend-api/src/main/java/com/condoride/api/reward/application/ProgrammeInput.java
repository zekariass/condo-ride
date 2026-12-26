package com.condoride.api.reward.application;

import java.time.LocalDate;
import java.util.Collection;
import java.util.List;
import java.util.Set;
import java.util.UUID;

import com.condoride.api.platform.money.Money;
import com.condoride.api.platform.web.problem.FieldErrors;
import com.condoride.api.reward.application.RewardTypes.Audience;
import com.condoride.api.reward.application.RewardTypes.Metric;
import com.condoride.api.reward.application.RewardTypes.Period;
import com.condoride.api.reward.application.RewardTypes.ProgrammeKind;
import com.condoride.jooq.reward.tables.records.ProgrammesRecord;
import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

/**
 * The terms of a programme as staff write them. Members that do not belong to the kind are refused, so that nobody
 * believes in a rule that is not there.
 *
 * <ul>
 * <li>CASH_REWARD: metric, threshold, period, minRiders, amount
 * <li>COMMISSION_FREE_JOURNEY: metric, threshold, period, minRiders, freeJourneys, maxAmount (per journey), validDays
 * <li>CASHBACK: amount, or percent and maxAmount; validDays and perPersonCap if wanted
 * <li>REFERRAL: threshold (paid rides of the friend), amount (for who invited), friendAmount; validDays and
 * perPersonCap if wanted
 * </ul>
 */
@Schema(name = "RewardProgrammeInput")
public record ProgrammeInput(@NotNull ProgrammeKind kind, @NotBlank @Size(max = 60) String nameEn,
		@NotBlank @Size(max = 60) String nameAm, @NotNull LocalDate startsOn, @Schema(nullable = true) LocalDate endsOn,
		@NotNull Money budget, @Schema(nullable = true) Metric metric, @Schema(nullable = true) Integer threshold,
		@Schema(nullable = true) Period period, @Schema(nullable = true) Integer minRiders, boolean peakOnly,
		@Schema(nullable = true, description = "Drivers; default true") Boolean stackable,
		@Schema(nullable = true) @Size(max = 100) List<@NotNull UUID> routeIds,
		@Schema(nullable = true) @Size(max = 10) List<@NotNull String> vehicleCategories,
		@Schema(nullable = true) Money amount, @Schema(nullable = true) Money friendAmount,
		@Schema(nullable = true) Integer percent, @Schema(nullable = true) Money maxAmount,
		@Schema(nullable = true) Integer freeJourneys, @Schema(nullable = true) Integer validDays,
		@Schema(nullable = true) Money perPersonCap) {

	static final Money MAX_BUDGET = Money.birr(5_000_000);

	private static final Money MAX_REWARD = Money.birr(20_000);

	private static final int MAX_THRESHOLD = 1_000;

	private static final int MAX_DAYS = 730;

	/** Writes the terms into the row, or fails with every error at once. */
	void apply(ProgrammesRecord row, LocalDate today, Set<UUID> knownRoutes, Set<String> knownCategories) {
		FieldErrors errors = new FieldErrors();
		boolean drivers = kind.audience() == Audience.DRIVERS;
		boolean journeys = kind == ProgrammeKind.COMMISSION_FREE_JOURNEY;
		boolean cashback = kind == ProgrammeKind.CASHBACK;
		boolean referral = kind == ProgrammeKind.REFERRAL;
		if (endsOn != null && (endsOn.isBefore(startsOn) || endsOn.isBefore(today))) {
			errors.add("endsOn", "must not be before the first day, nor in the past");
		}
		check(errors, "metric", metric, drivers);
		check(errors, "period", period, drivers);
		number(errors, "minRiders", minRiders, drivers, 60);
		number(errors, "threshold", threshold, drivers || referral, referral ? 50 : MAX_THRESHOLD);
		number(errors, "freeJourneys", freeJourneys, journeys, 100);
		if (cashback || referral) {
			optionalNumber(errors, "validDays", validDays, MAX_DAYS);
			if (perPersonCap != null) {
				money(errors, "perPersonCap", perPersonCap, true, MAX_REWARD);
			}
		}
		else {
			number(errors, "validDays", validDays, journeys, MAX_DAYS);
			money(errors, "perPersonCap", perPersonCap, false, MAX_REWARD);
		}
		if (cashback && (amount == null) == (percent == null)) {
			errors.add("amount", "send either amount or percent");
		}
		else {
			money(errors, "amount", amount, kind == ProgrammeKind.CASH_REWARD || referral || cashback && percent == null,
					MAX_REWARD);
			number(errors, "percent", percent, cashback && amount == null, 100);
			money(errors, "maxAmount", maxAmount, journeys || cashback && percent != null, MAX_REWARD);
		}
		money(errors, "friendAmount", friendAmount, referral, MAX_REWARD);
		if (referral && peakOnly) {
			errors.add("peakOnly", "does not belong to this kind");
		}
		if (!drivers && Boolean.FALSE.equals(stackable)) {
			errors.add("stackable", "does not belong to this kind");
		}
		List<UUID> routes = distinct(routeIds);
		if (referral && !routes.isEmpty()) {
			errors.add("routeIds", "does not belong to this kind");
		}
		else if (!knownRoutes.containsAll(routes)) {
			errors.add("routeIds", "holds an unknown route");
		}
		List<String> categories = distinct(vehicleCategories);
		if (!drivers && !categories.isEmpty()) {
			errors.add("vehicleCategories", "does not belong to this kind");
		}
		else if (!knownCategories.containsAll(categories)) {
			errors.add("vehicleCategories", "holds an unknown category");
		}
		money(errors, "budget", budget, true, MAX_BUDGET);
		errors.throwIfAny();
		row.setKind(kind.name())
			.setNameEn(nameEn.strip())
			.setNameAm(nameAm.strip())
			.setStartsOn(startsOn)
			.setEndsOn(endsOn)
			.setBudgetMinor(budget.amountMinor())
			.setMetric(metric == null ? null : metric.name())
			.setThreshold(threshold)
			.setPeriod(period == null ? null : period.name())
			.setMinRiders(minRiders)
			.setPeakOnly(peakOnly)
			.setStackable(!Boolean.FALSE.equals(stackable))
			.setRouteIds(routes.toArray(UUID[]::new))
			.setVehicleCategories(categories.toArray(String[]::new))
			.setAmountMinor(minor(amount))
			.setFriendAmountMinor(minor(friendAmount))
			.setPercent(percent)
			.setMaxAmountMinor(minor(maxAmount))
			.setFreeJourneys(freeJourneys)
			.setValidDays(validDays)
			.setPerPersonCapMinor(minor(perPersonCap));
		if (budget.amountMinor() < Terms.dearest(row)) {
			throw FieldErrors.of("budget", "must be enough for one reward");
		}
	}

	private static void check(FieldErrors errors, String field, Object value, boolean wanted) {
		if (wanted && value == null) {
			errors.add(field, "is required");
		}
		else if (!wanted && value != null) {
			errors.add(field, "does not belong to this kind");
		}
	}

	private static void number(FieldErrors errors, String field, Integer value, boolean wanted, int max) {
		check(errors, field, value, wanted);
		if (wanted) {
			optionalNumber(errors, field, value, max);
		}
	}

	private static void optionalNumber(FieldErrors errors, String field, Integer value, int max) {
		if (value != null && (value < 1 || value > max)) {
			errors.add(field, "must be between 1 and " + max);
		}
	}

	private static void money(FieldErrors errors, String field, Money value, boolean wanted, Money max) {
		check(errors, field, value, wanted);
		if (!wanted || value == null) {
			return;
		}
		if (!Money.ETB.equals(value.currency())) {
			errors.add(field, "must be in ETB");
		}
		else if (value.amountMinor() < 100 || value.isGreaterThan(max)) {
			errors.add(field, "must be between 100 and " + max.amountMinor() + " santim");
		}
	}

	private static <T> List<T> distinct(Collection<T> values) {
		return values == null ? List.of() : values.stream().distinct().toList();
	}

	private static Long minor(Money amount) {
		return amount == null ? null : amount.amountMinor();
	}

}
