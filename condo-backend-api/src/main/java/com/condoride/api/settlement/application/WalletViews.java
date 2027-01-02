package com.condoride.api.settlement.application;

import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.UUID;

import com.condoride.api.booking.application.DriverRunViews.CashEligibilityView;
import com.condoride.api.platform.money.Money;
import io.swagger.v3.oas.annotations.media.Schema;

/** What a driver sees of their money (API specification §2.5, §3.9). */
public final class WalletViews {

	private WalletViews() {
	}

	/**
	 * @param earningsBalance from rewards and rides paid online: pays commission when the driver asks, and will be paid out
	 * @param payTo where to transfer the commission; empty: get in touch with Condo Ride
	 * @param oldestOwedSince absent when nothing is owed
	 */
	@Schema(name = "DriverWallet")
	public record Wallet(Money commissionOwed, Money prepaidBalance, Money earningsBalance,
			CashEligibilityView cashEligibility, List<PayTo> payTo,
			@Schema(types = { "string", "null" }, format = "date-time") Instant oldestOwedSince) {
	}

	/** An account of Condo Ride. */
	@Schema(name = "DriverWalletPayTo")
	public record PayTo(String bankEn, String bankAm, String accountName, String accountNumber) {
	}

	/** The commission of one ride. */
	@Schema(name = "DriverLiability")
	public record Liability(UUID id, UUID rideId, LiabilityRoute route, Instant completedAt, Money cashFares,
			Money amount, Money outstanding, LiabilityStatus status) {
	}

	@Schema(name = "DriverLiabilityRoute")
	public record LiabilityRoute(String code, String nameEn, String nameAm) {
	}

	/** Which liabilities to list. */
	public enum LiabilityScope {

		OPEN, CLOSED

	}

	/** @param amount above zero; {@code type} says what it did */
	@Schema(name = "DriverWalletTransaction")
	public record Transaction(String id, Instant at, TransactionType type, Money amount,
			@Schema(types = { "string", "null" }, format = "uuid") UUID rideId,
			@Schema(types = { "string", "null" }) String routeCode) {
	}

	public enum TransactionType {

		/** Owed for a cash ride. */
		COMMISSION,
		/** The part of a payment that paid commission. */
		PAYMENT,
		/** Commission paid from the prepaid balance. */
		FROM_PREPAID,
		/** Commission paid from the earnings balance, because the driver asked for it. */
		FROM_EARNINGS,
		/** Added to the earnings balance: online fares of a ride, without the commission. */
		FARES,
		/** Added to the earnings balance: a reward. */
		REWARD,
		/** A reward that was given by mistake. */
		REWARD_TAKEN_BACK,
		/** Added to the prepaid balance: the rest of a payment, or what a correction gave back. */
		TO_PREPAID,
		/** Commission that is not owed any more because the ride should not have cost any. */
		CORRECTION,
		/** Commission that nobody expects any more. */
		WRITE_OFF

	}

	public enum EarningsPeriod {

		DAY, WEEK, MONTH

	}

	/**
	 * @param from first day in Addis Ababa, {@code to} the last one
	 * @param pickupSurcharges paid on top of the fares for pickups from a block, without commission
	 * @param net fares and pickup surcharges minus commission; {@code previousNet} of the period before; while this one is still running,
	 * only of as many days from its start as have begun in this one
	 * @param riders travellers who were carried, one per seat
	 * @param seatFillPercent of the seats offered; absent without trips
	 * @param days every day of the period, also those without trips and those to come
	 */
	@Schema(name = "DriverEarnings")
	public record Earnings(EarningsPeriod period, LocalDate from, LocalDate to, Money net, Money previousNet,
			Money fares, Money cashFares, Money digitalFares, Money pickupSurcharges, Money commission, int trips, int riders,
			@Schema(types = { "integer", "null" }) Integer seatFillPercent, List<EarningsDay> days) {
	}

	@Schema(name = "DriverEarningsDay")
	public record EarningsDay(LocalDate date, Money net, int trips) {
	}

}
