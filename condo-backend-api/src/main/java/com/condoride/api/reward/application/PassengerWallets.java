package com.condoride.api.reward.application;

import java.time.Clock;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;

import com.condoride.api.ledger.application.Ledger;
import com.condoride.api.ledger.application.LedgerAccount;
import com.condoride.api.platform.money.Money;
import com.condoride.api.platform.time.TimeConfig;
import com.condoride.api.reward.application.RewardTypes.CreditStatus;
import com.condoride.api.reward.application.RewardTypes.ProgrammeKind;
import com.condoride.api.reward.application.RewardViews.CashbackOffer;
import com.condoride.api.reward.application.RewardViews.CreditEntry;
import com.condoride.api.reward.application.RewardViews.CreditEvent;
import com.condoride.api.reward.application.RewardViews.EnteredCode;
import com.condoride.api.reward.application.RewardViews.Invitation;
import com.condoride.api.reward.application.RewardViews.RideCredit;
import com.condoride.api.reward.application.RewardViews.RouteRef;
import com.condoride.api.reward.infrastructure.CreditStore;
import com.condoride.api.reward.infrastructure.CreditStore.Invited;
import com.condoride.api.reward.infrastructure.ProgrammeStore;
import com.condoride.jooq.reward.tables.records.CreditsRecord;
import com.condoride.jooq.reward.tables.records.ProgrammesRecord;
import com.condoride.jooq.reward.tables.records.ReferralsRecord;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** A passenger's ride credit, and how to get more of it. */
@Service
public class PassengerWallets {

	private static final int LATEST = 50;

	private final CreditStore credits;

	private final ProgrammeStore programmes;

	private final ProgrammeRoutes routes;

	private final Referrals referrals;

	private final Ledger ledger;

	private final Clock clock;

	PassengerWallets(CreditStore credits, ProgrammeStore programmes, ProgrammeRoutes routes, Referrals referrals,
			Ledger ledger, Clock clock) {
		this.credits = credits;
		this.programmes = programmes;
		this.routes = routes;
		this.referrals = referrals;
		this.ledger = ledger;
		this.clock = clock;
	}

	/** Makes the invitation code when there is a campaign for it. */
	@Transactional
	public RideCredit wallet(UUID userId) {
		Optional<ProgrammesRecord> campaign = referrals.campaign();
		return new RideCredit(ledger.balance(LedgerAccount.PASSENGER_PROMOTIONAL_BALANCE, userId), false, offers(),
				campaign.map(row -> invitation(userId, row)).orElse(null),
				campaign.isPresent() && referrals.canClaim(userId), enteredCode(userId),
				history(credits.ofUser(userId, LATEST)));
	}

	private List<CashbackOffer> offers() {
		List<ProgrammesRecord> running = programmes.running(Set.of(ProgrammeKind.CASHBACK),
				LocalDate.ofInstant(clock.instant(), TimeConfig.ADDIS_ABABA));
		Map<UUID, List<RouteRef>> routesOf = routes.of(running);
		return running.stream()
			.map(row -> new CashbackOffer(row.getId(), row.getNameEn(), row.getNameAm(), money(row.getAmountMinor()),
					row.getPercent(), money(row.getMaxAmountMinor()), row.getPeakOnly(), routesOf.get(row.getId()),
					row.getEndsOn()))
			.toList();
	}

	private Invitation invitation(UUID userId, ProgrammesRecord campaign) {
		Invited invited = credits.invited(userId);
		return new Invitation(referrals.code(userId), money(campaign.getAmountMinor()),
				money(campaign.getFriendAmountMinor()), campaign.getThreshold(), invited.all(), invited.rewarded());
	}

	private EnteredCode enteredCode(UUID userId) {
		ReferralsRecord referral = credits.referralOf(userId).orElse(null);
		if (referral == null) {
			return null;
		}
		ProgrammesRecord promised = programmes.find(referral.getProgrammeId()).orElseThrow();
		boolean rewarded = "REWARDED".equals(referral.getStatus());
		return new EnteredCode(money(promised.getFriendAmountMinor()), promised.getThreshold(),
				rewarded ? promised.getThreshold() : Math.min(referrals.ridesMade(referral), promised.getThreshold()),
				rewarded);
	}

	/** Credit that is gone shows twice: when it came, and when it went. */
	private static List<CreditEntry> history(List<CreditsRecord> rows) {
		List<CreditEntry> entries = new ArrayList<>();
		for (CreditsRecord row : rows) {
			Money amount = money(row.getAmountMinor());
			boolean active = CreditStatus.ACTIVE.name().equals(row.getStatus());
			entries.add(new CreditEntry(row.getId(), CreditEvent.valueOf(row.getSource()), amount, row.getCreatedAt(),
					active ? row.getExpiresAt() : null));
			if (!active) {
				entries.add(new CreditEntry(row.getId(), CreditEvent.valueOf(row.getStatus()), amount, row.getClosedAt(),
						null));
			}
		}
		entries.sort(Comparator.comparing(CreditEntry::at).reversed());
		return entries;
	}

	private static Money money(Long santim) {
		return santim == null ? null : Money.etb(santim);
	}

}
