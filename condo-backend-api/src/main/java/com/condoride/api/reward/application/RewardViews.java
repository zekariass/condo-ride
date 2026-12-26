package com.condoride.api.reward.application;

import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.UUID;

import com.condoride.api.platform.money.Money;
import com.condoride.api.reward.application.RewardTypes.Audience;
import com.condoride.api.reward.application.RewardTypes.AwardStatus;
import com.condoride.api.reward.application.RewardTypes.CreditSource;
import com.condoride.api.reward.application.RewardTypes.Metric;
import com.condoride.api.reward.application.RewardTypes.Period;
import com.condoride.api.reward.application.RewardTypes.ProgrammeKind;
import com.condoride.api.reward.application.RewardTypes.ProgrammeStatus;
import io.swagger.v3.oas.annotations.media.Schema;

/** Response shapes (API specification §2.4, §2.5, §2.9.12). */
public final class RewardViews {

	private RewardViews() {
	}

	@Schema(name = "RewardRoute")
	public record RouteRef(UUID id, String code, String nameEn, String nameAm) {
	}

	// ------------------------------------------------------------------------------------------------ drivers

	/**
	 * @param freeJourneys those that end first are used first, without being asked for
	 * @param programmes what can be earned now, and what was reached and still waits for its reward
	 * @param awards the latest, newest first
	 */
	@Schema(name = "DriverRewards")
	public record DriverRewards(List<FreeJourneys> freeJourneys, List<Goal> programmes, List<Award> awards) {
	}

	/** @param maxPerJourney commission above this is owed as usual */
	@Schema(name = "FreeJourneys")
	public record FreeJourneys(UUID awardId, String nameEn, String nameAm, int left, int granted, Money maxPerJourney,
			Instant expiresAt) {
	}

	/**
	 * @param value of {@code threshold}, in the period that runs now
	 * @param periodEndsOn the last day to reach it; absent when no end is set
	 * @param waiting reached, but the budget is used up: the reward comes when there is money for it
	 * @param minRiders a trip with fewer paying travellers does not count
	 * @param routes and {@code vehicleCategories}: empty for all
	 */
	@Schema(name = "DriverRewardGoal")
	public record Goal(UUID id, String nameEn, String nameAm, Metric metric, int threshold, int value, Period period,
			@Schema(types = { "string", "null" }, format = "date") LocalDate periodEndsOn, boolean reached,
			boolean waiting, int minRiders, boolean peakOnly, List<RouteRef> routes, List<String> vehicleCategories,
			RewardOffer reward) {
	}

	/** Either money, or free journeys with an amount per journey. */
	@Schema(name = "DriverRewardOffer")
	public record RewardOffer(@Schema(nullable = true) Money amount,
			@Schema(types = { "integer", "null" }) Integer freeJourneys, @Schema(nullable = true) Money maxPerJourney,
			@Schema(types = { "integer", "null" }) Integer validDays) {
	}

	@Schema(name = "DriverAward")
	public record Award(UUID id, String nameEn, String nameAm, @Schema(nullable = true) Money amount,
			@Schema(types = { "integer", "null" }) Integer freeJourneys, AwardStatus status, Instant at) {
	}

	// ------------------------------------------------------------------------------------------------ passengers

	/**
	 * @param usable whether credit can be spent: not before rides can be paid in the app (M6)
	 * @param invitation absent while no campaign for invitations runs
	 * @param canEnterCode new here, and no code entered yet
	 * @param enteredCode what the caller gets for having used somebody's code
	 * @param history newest first
	 */
	@Schema(name = "RideCredit")
	public record RideCredit(Money balance, boolean usable, List<CashbackOffer> offers,
			@Schema(nullable = true) Invitation invitation, boolean canEnterCode,
			@Schema(nullable = true) EnteredCode enteredCode, List<CreditEntry> history) {
	}

	/** Either {@code amount}, or {@code percent} of the fare up to {@code maxAmount}. */
	@Schema(name = "CashbackOffer")
	public record CashbackOffer(UUID id, String nameEn, String nameAm, @Schema(nullable = true) Money amount,
			@Schema(types = { "integer", "null" }) Integer percent, @Schema(nullable = true) Money maxAmount,
			boolean peakOnly, List<RouteRef> routes,
			@Schema(types = { "string", "null" }, format = "date") LocalDate endsOn) {
	}

	/** @param rides both get their credit after so many paid rides of the friend */
	@Schema(name = "Invitation")
	public record Invitation(String code, Money amount, Money friendAmount, int rides, int invited, int rewarded) {
	}

	@Schema(name = "EnteredInvitationCode")
	public record EnteredCode(Money amount, int rides, int ridesMade, boolean rewarded) {
	}

	/** @param amount above zero; USED, EXPIRED and TAKEN_BACK lower the balance */
	@Schema(name = "RideCreditEntry")
	public record CreditEntry(UUID id, CreditEvent type, Money amount, Instant at,
			@Schema(types = { "string", "null" }, format = "date-time") Instant expiresAt) {
	}

	@Schema(name = "RideCreditEvent")
	public enum CreditEvent {

		CASHBACK, INVITED_SOMEBODY, WAS_INVITED, USED, EXPIRED, TAKEN_BACK

	}

	// ------------------------------------------------------------------------------------------------ staff

	/**
	 * @param outOfBudget paused by itself, because the next reward costs more than is left
	 * @param waitingForApproval a draft that somebody asked to start
	 * @param budgetUsed given, and set aside for free journeys not yet used
	 * @param onTheWay drivers who have begun and not reached the goal in the current period, or friends who have not
	 * ridden often enough yet
	 * @param rewarded people who have received something
	 */
	@Schema(name = "RewardProgramme")
	public record Programme(UUID id, Audience audience, ProgrammeKind kind, ProgrammeStatus status, boolean outOfBudget,
			boolean waitingForApproval, String nameEn, String nameAm, LocalDate startsOn,
			@Schema(types = { "string", "null" }, format = "date") LocalDate endsOn, Money budget, Money budgetUsed,
			@Schema(nullable = true) Metric metric, @Schema(types = { "integer", "null" }) Integer threshold,
			@Schema(nullable = true) Period period, @Schema(types = { "integer", "null" }) Integer minRiders,
			boolean peakOnly, boolean stackable, List<RouteRef> routes, List<String> vehicleCategories,
			@Schema(nullable = true) Money amount, @Schema(nullable = true) Money friendAmount,
			@Schema(types = { "integer", "null" }) Integer percent, @Schema(nullable = true) Money maxAmount,
			@Schema(types = { "integer", "null" }) Integer freeJourneys,
			@Schema(types = { "integer", "null" }) Integer validDays, @Schema(nullable = true) Money perPersonCap,
			int onTheWay, int rewarded, int version) {
	}

	/**
	 * @param waitingForBudget drivers who reached the goal and get their reward when the budget is raised
	 * @param openRequests types of the approval requests nobody has decided yet
	 */
	@Schema(name = "RewardProgrammeDetail")
	public record ProgrammeDetail(Programme programme, String createdBy,
			@Schema(types = { "string", "null" }) String approvedBy,
			@Schema(types = { "string", "null" }, format = "date-time") Instant activatedAt,
			@Schema(types = { "string", "null" }, format = "date-time") Instant endedAt, int waitingForBudget,
			List<String> openRequests) {
	}

	/**
	 * What one person received.
	 *
	 * @param periodStart first day of the week or month in which the goal was reached
	 * @param source for passengers
	 * @param takeBackRequested somebody asked for it and nobody has decided yet
	 */
	@Schema(name = "GivenReward")
	public record Given(UUID id, UUID personId, String person, String phoneMasked,
			@Schema(types = { "string", "null" }, format = "date") LocalDate periodStart,
			@Schema(nullable = true) CreditSource source, @Schema(nullable = true) Money amount,
			@Schema(types = { "integer", "null" }) Integer freeJourneys,
			@Schema(types = { "integer", "null" }) Integer journeysLeft, AwardStatus status, Instant at,
			@Schema(types = { "string", "null" }, format = "date-time") Instant expiresAt, boolean takeBackRequested) {
	}

	/**
	 * What rewards cost in a month, compared with what the commission brought in.
	 *
	 * @param commission of completed rides, with the commission that free journeys took off
	 * @param driverRewards money, and that commission
	 * @param passengerCredit given, less what expired or was taken back
	 * @param left {@code commission} less both; may be below zero
	 */
	@Schema(name = "RewardSummary")
	public record Summary(@Schema(example = "2026-12") String month, Money commission, Money driverRewards,
			Money passengerCredit, Money left) {
	}

}
