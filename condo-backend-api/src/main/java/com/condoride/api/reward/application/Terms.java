package com.condoride.api.reward.application;

import java.time.Instant;
import java.time.LocalDate;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.UUID;

import com.condoride.api.platform.money.Money;
import com.condoride.api.reward.application.RewardTypes.Period;
import com.condoride.api.reward.application.RewardTypes.ProgrammeKind;
import com.condoride.api.reward.application.RewardTypes.ProgrammeStatus;
import com.condoride.jooq.reward.tables.records.ProgrammesRecord;

/** What the row of a programme means. */
final class Terms {

	private Terms() {
	}

	static ProgrammeKind kind(ProgrammesRecord programme) {
		return ProgrammeKind.valueOf(programme.getKind());
	}

	static boolean is(ProgrammesRecord programme, ProgrammeStatus status) {
		return status.name().equals(programme.getStatus());
	}

	static Period period(ProgrammesRecord programme) {
		return Period.valueOf(programme.getPeriod());
	}

	/** What one reward can cost at most, in santim. */
	static long dearest(ProgrammesRecord programme) {
		return switch (kind(programme)) {
			case CASH_REWARD -> programme.getAmountMinor();
			case COMMISSION_FREE_JOURNEY -> Math.multiplyExact(programme.getMaxAmountMinor(), programme.getFreeJourneys());
			case CASHBACK -> programme.getPercent() == null ? programme.getAmountMinor() : programme.getMaxAmountMinor();
			case REFERRAL -> programme.getAmountMinor() + programme.getFriendAmountMinor();
		};
	}

	/** Of one fare, in santim; may be zero. */
	static long cashback(ProgrammesRecord programme, Money fare) {
		return programme.getPercent() == null ? programme.getAmountMinor()
				: Math.min(fare.basisPoints(programme.getPercent() * 100L).amountMinor(), programme.getMaxAmountMinor());
	}

	/** {@code null}: never. */
	static Instant expiry(ProgrammesRecord programme, Instant now) {
		return programme.getValidDays() == null ? null : now.plus(programme.getValidDays(), ChronoUnit.DAYS);
	}

	/** Whether a ride belongs to it: completed after the start, on one of its days, routes and vehicles, in peak hours. */
	static boolean covers(ProgrammesRecord programme, CompletedRun ride) {
		LocalDate day = ride.day();
		return is(programme, ProgrammeStatus.ACTIVE) && !ride.completedAt().isBefore(programme.getActivatedAt())
				&& !day.isBefore(programme.getStartsOn())
				&& (programme.getEndsOn() == null || !day.isAfter(programme.getEndsOn()))
				&& (!programme.getPeakOnly() || ride.peak()) && allows(programme.getRouteIds(), ride.routeId())
				&& allows(programme.getVehicleCategories(), ride.vehicleCategory());
	}

	static <T> boolean allows(T[] only, T value) {
		return only.length == 0 || List.of(only).contains(value);
	}

	/**
	 * A completed ride as rewards see it.
	 *
	 * @param day of the completion in Addis Ababa
	 * @param riders travellers who paid, one per seat
	 */
	record CompletedRun(UUID rideId, UUID driverId, Instant completedAt, LocalDate day, boolean onTime, boolean peak,
			UUID routeId, String vehicleCategory, int riders) {
	}

}
