package com.condoride.api.reward.application;

import java.time.Instant;
import java.util.UUID;

import com.condoride.api.ledger.application.Ledger;
import com.condoride.api.ledger.application.LedgerAccount;
import com.condoride.api.platform.money.Money;
import com.condoride.api.platform.privacy.DataCopy;
import com.condoride.api.platform.privacy.DataCopy.Chapter;
import com.condoride.api.platform.privacy.DataCopy.Word;
import com.condoride.api.platform.privacy.PersonalData;
import com.condoride.api.reward.infrastructure.CreditStore;
import com.condoride.api.reward.infrastructure.DriverRewardStore;

import org.springframework.stereotype.Component;

/** Ride credit ends with the account; who invited whom stays without names, so that nobody is invited twice. */
@Component
class RewardPersonalData implements PersonalData {

	private final CreditStore credits;

	private final DriverRewardStore rewards;

	private final RideCredits rideCredits;

	private final Ledger ledger;

	RewardPersonalData(CreditStore credits, DriverRewardStore rewards, RideCredits rideCredits, Ledger ledger) {
		this.credits = credits;
		this.rewards = rewards;
		this.rideCredits = rideCredits;
		this.ledger = ledger;
	}

	@Override
	public Money lostWithAccount(UUID userId) {
		return ledger.balance(LedgerAccount.PASSENGER_PROMOTIONAL_BALANCE, userId);
	}

	@Override
	public void erase(UUID userId, Instant now) {
		rideCredits.forfeit(userId);
		credits.deleteCode(userId);
	}

	@Override
	public void copyTo(UUID userId, DataCopy copy) {
		var creditRows = copy.table(Chapter.CREDIT, "at", "reason", "amount", "left", "status", "expiresAt");
		credits.ofUser(userId, Integer.MAX_VALUE)
			.forEach(credit -> creditRows.row(credit.getCreatedAt(), new Word(credit.getSource()),
					Money.etb(credit.getAmountMinor()), Money.etb(credit.getRemainingMinor()), new Word(credit.getStatus()),
					credit.getExpiresAt()));

		// Not who the others are.
		String code = credits.code(userId).orElse(null);
		var referral = credits.referralOf(userId);
		if (code != null || referral.isPresent()) {
			var invited = credits.invited(userId);
			copy.table(Chapter.INVITATIONS, "myCode", "invitedPeople", "rewardedPeople", "invitedAt")
				.row(code, invited.all(), invited.rewarded(), referral.map(row -> row.getCreatedAt()).orElse(null));
		}

		var awardRows = copy.table(Chapter.REWARDS, "at", "reason", "amount", "journeys", "left", "status", "expiresAt");
		rewards.ofDriver(userId, Integer.MAX_VALUE)
			.forEach(award -> awardRows.row(award.getIssuedAt(), new Word(award.getRewardType()),
					award.getAmountMinor() == null ? null : Money.etb(award.getAmountMinor()), award.getJourneysGranted(),
					award.getJourneysLeft(), new Word(award.getStatus()), award.getExpiresAt()));
	}

}
