package com.condoride.api.reward.application;

import java.time.Clock;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import com.condoride.api.booking.application.PaidTrips.PaidTrip;
import com.condoride.api.ledger.application.Journal;
import com.condoride.api.ledger.application.Journal.Actor;
import com.condoride.api.ledger.application.Journal.Lines;
import com.condoride.api.ledger.application.Journal.Ref;
import com.condoride.api.ledger.application.Ledger;
import com.condoride.api.ledger.application.LedgerAccount;
import com.condoride.api.notification.application.Notice;
import com.condoride.api.notification.application.Notice.Amount;
import com.condoride.api.notification.application.Notice.Target;
import com.condoride.api.notification.application.Notice.TargetKind;
import com.condoride.api.notification.application.NoticeType;
import com.condoride.api.notification.application.Notifier;
import com.condoride.api.platform.id.Ids;
import com.condoride.api.platform.money.Money;
import com.condoride.api.platform.web.problem.ApiException;
import com.condoride.api.platform.web.problem.ErrorCode;
import com.condoride.api.reward.application.RewardTypes.CreditSource;
import com.condoride.api.reward.application.RewardTypes.CreditStatus;
import com.condoride.api.reward.application.RewardTypes.ProgrammeKind;
import com.condoride.api.reward.application.Terms.CompletedRun;
import com.condoride.api.reward.infrastructure.CreditStore;
import com.condoride.api.reward.infrastructure.ProgrammeStore;
import com.condoride.jooq.reward.tables.records.CreditsRecord;
import com.condoride.jooq.reward.tables.records.ProgrammesRecord;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

/**
 * Ride credit of passengers (product requirements §19): a promise of Condo Ride, never bought and never paid out. It is
 * spent on rides that are paid in the app, which come with M6.
 */
@Service
public class RideCredits {

	private final CreditStore credits;

	private final ProgrammeStore programmes;

	private final RewardBudget budget;

	private final Ledger ledger;

	private final Notifier notifier;

	private final Clock clock;

	RideCredits(CreditStore credits, ProgrammeStore programmes, RewardBudget budget, Ledger ledger, Notifier notifier,
			Clock clock) {
		this.credits = credits;
		this.programmes = programmes;
		this.budget = budget;
		this.ledger = ledger;
		this.notifier = notifier;
		this.clock = clock;
	}

	/** Every paid booking of the ride gets something from one campaign at most: the one that was started first. */
	@Transactional(propagation = Propagation.MANDATORY)
	void cashback(CompletedRun ride, List<PaidTrip> trips, List<ProgrammesRecord> locked) {
		List<ProgrammesRecord> campaigns = locked.stream()
			.filter(programme -> Terms.kind(programme) == ProgrammeKind.CASHBACK && Terms.covers(programme, ride))
			.sorted(Comparator.comparing(ProgrammesRecord::getActivatedAt).thenComparing(ProgrammesRecord::getId))
			.toList();
		for (PaidTrip trip : trips) {
			if (trip.passengerId().equals(ride.driverId())
					|| credits.exists(trip.passengerId(), CreditSource.CASHBACK.name(), trip.bookingId())) {
				continue;
			}
			for (ProgrammesRecord campaign : campaigns) {
				long amount = capped(campaign, trip.passengerId(), Terms.cashback(campaign, trip.fare()));
				if (amount > 0 && budget.spend(campaign, amount)) {
					give(campaign, trip.passengerId(), CreditSource.CASHBACK, new Ref("BOOKING", trip.bookingId()), amount);
					break;
				}
			}
		}
	}

	/** What is left for this person of {@code wanted}, in santim. */
	long capped(ProgrammesRecord campaign, UUID userId, long wanted) {
		return campaign.getPerPersonCapMinor() == null ? wanted
				: Math.clamp(campaign.getPerPersonCapMinor() - credits.received(campaign.getId(), userId), 0, wanted);
	}

	/** The budget has been charged. */
	void give(ProgrammesRecord campaign, UUID userId, CreditSource source, Ref about, long santim) {
		Instant now = now();
		UUID id = Ids.newId();
		Money amount = Money.etb(santim);
		UUID journal = ledger.post(new Journal("CREDIT_GRANTED", "CREDIT_GRANTED:%s:%s:%s".formatted(source, about.id(), userId),
				about, null, now, Actor.SYSTEM, null,
				new Lines(userId).debit(LedgerAccount.PASSENGER_PROMOTION_EXPENSE, amount)
					.credit(LedgerAccount.PASSENGER_PROMOTIONAL_BALANCE, amount)
					.list()));
		credits.insert(new CreditsRecord().setId(id)
			.setUserId(userId)
			.setProgrammeId(campaign.getId())
			.setSource(source.name())
			.setSourceRef(about.id())
			.setAmountMinor(santim)
			.setRemainingMinor(santim)
			.setExpiresAt(Terms.expiry(campaign, now))
			.setStatus(CreditStatus.ACTIVE.name())
			.setJournalId(journal)
			.setCreatedAt(now));
		notifier.send(new Notice(source == CreditSource.CASHBACK ? NoticeType.CREDIT_FOR_RIDE : NoticeType.CREDIT_FOR_INVITATION,
				userId, Map.of("amount", new Amount(amount)), new Target(TargetKind.RIDE_CREDIT, userId, Map.of()),
				"CREDIT:" + id, null, null));
	}

	@Transactional
	public void expire(UUID creditId) {
		CreditsRecord credit = credits.lock(creditId).orElseThrow();
		if (CreditStatus.ACTIVE.name().equals(credit.getStatus()) && !credit.getExpiresAt().isAfter(clock.instant())) {
			close(credit, CreditStatus.EXPIRED, Actor.SYSTEM, null);
		}
	}

	/** The account goes, and what is left of its credit with it. */
	@Transactional(propagation = Propagation.MANDATORY)
	void forfeit(UUID userId) {
		credits.lockActive(userId).forEach(credit -> close(credit, CreditStatus.EXPIRED, Actor.SYSTEM, null));
	}

	/** What has not been spent. */
	@Transactional(propagation = Propagation.MANDATORY)
	void takeBack(CreditsRecord credit, UUID approvedBy, UUID approvalId) {
		requireOpen(credit);
		close(credit, CreditStatus.TAKEN_BACK, Actor.staff(approvedBy), approvalId);
	}

	static void requireOpen(CreditsRecord credit) {
		if (!CreditStatus.ACTIVE.name().equals(credit.getStatus())) {
			throw new ApiException(ErrorCode.INVALID_STATE, "problem.reward.closed");
		}
	}

	private void close(CreditsRecord credit, CreditStatus status, Actor actor, UUID approvalId) {
		Instant now = now();
		Money rest = Money.etb(credit.getRemainingMinor());
		String type = "CREDIT_" + status;
		ledger.post(new Journal(type, type + ":" + credit.getId(), new Ref("CREDIT", credit.getId()), credit.getJournalId(),
				now, actor, approvalId,
				new Lines(credit.getUserId()).debit(LedgerAccount.PASSENGER_PROMOTIONAL_BALANCE, rest)
					.credit(LedgerAccount.PASSENGER_PROMOTION_EXPENSE, rest)
					.list()));
		credits.close(credit.getId(), status.name(), now);
		programmes.release(credit.getProgrammeId(), rest.amountMinor());
	}

	private Instant now() {
		return clock.instant().truncatedTo(ChronoUnit.MICROS);
	}

}
