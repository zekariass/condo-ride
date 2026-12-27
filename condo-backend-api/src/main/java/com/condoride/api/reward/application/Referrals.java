package com.condoride.api.reward.application;

import java.security.SecureRandom;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.Locale;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;
import java.util.stream.IntStream;

import com.condoride.api.booking.application.PaidTrips;
import com.condoride.api.identity.application.AccountDirectory;
import com.condoride.api.ledger.application.Journal.Ref;
import com.condoride.api.platform.id.Ids;
import com.condoride.api.platform.ratelimit.RateLimiter;
import com.condoride.api.platform.time.TimeConfig;
import com.condoride.api.platform.web.problem.ApiException;
import com.condoride.api.platform.web.problem.ErrorCode;
import com.condoride.api.reward.application.RewardTypes.CreditSource;
import com.condoride.api.reward.application.RewardTypes.ProgrammeKind;
import com.condoride.api.reward.infrastructure.CreditStore;
import com.condoride.api.reward.infrastructure.ProgrammeStore;
import com.condoride.jooq.reward.tables.records.ProgrammesRecord;
import com.condoride.jooq.reward.tables.records.ReferralsRecord;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

/**
 * Passengers invite new passengers with a code (product requirements §19). Both get credit once the new one has paid
 * for enough rides, under the terms of the campaign that ran when the code was entered.
 */
@Service
public class Referrals {

	private static final String PREFIX = "CONDO-";

	/** Without 0, O, 1, I and L, which look alike. */
	private static final String LETTERS = "23456789ABCDEFGHJKMNPQRSTUVWXYZ";

	private static final int LENGTH = 5;

	private final SecureRandom random = new SecureRandom();

	private final CreditStore credits;

	private final ProgrammeStore programmes;

	private final RideCredits rideCredits;

	private final RewardBudget budget;

	private final PaidTrips trips;

	private final AccountDirectory accounts;

	private final RateLimiter limiter;

	private final RewardProperties properties;

	private final Clock clock;

	Referrals(CreditStore credits, ProgrammeStore programmes, RideCredits rideCredits, RewardBudget budget,
			PaidTrips trips, AccountDirectory accounts, RateLimiter limiter, RewardProperties properties, Clock clock) {
		this.credits = credits;
		this.programmes = programmes;
		this.rideCredits = rideCredits;
		this.budget = budget;
		this.trips = trips;
		this.accounts = accounts;
		this.limiter = limiter;
		this.properties = properties;
		this.clock = clock;
	}

	/** The campaign for invitations that runs now; the one that was started first, if there are several. */
	Optional<ProgrammesRecord> campaign() {
		return programmes
			.running(Set.of(ProgrammeKind.REFERRAL), LocalDate.ofInstant(clock.instant(), TimeConfig.ADDIS_ABABA))
			.stream()
			.findFirst();
	}

	/** This person's own code; made when it is first needed. */
	@Transactional(propagation = Propagation.MANDATORY)
	String code(UUID userId) {
		// Another person's code is hit once in a very long while, and again even more rarely.
		for (int attempt = 0; attempt < 5; attempt++) {
			Optional<String> code = credits.code(userId);
			if (code.isPresent()) {
				return code.get();
			}
			credits.insertCode(userId, PREFIX + IntStream.range(0, LENGTH)
				.mapToObj(i -> String.valueOf(LETTERS.charAt(random.nextInt(LETTERS.length()))))
				.collect(Collectors.joining()), now());
		}
		return credits.code(userId).orElseThrow(() -> new IllegalStateException("no free invitation code found"));
	}

	/** Whether this person is new enough to enter a code, and has not entered one. */
	boolean canClaim(UUID userId) {
		return isNew(userId) && credits.referralOf(userId).isEmpty();
	}

	private boolean isNew(UUID userId) {
		return accounts.signedUpAt(userId)
			.filter(at -> at.plus(properties.claimWithin()).isAfter(clock.instant()))
			.isPresent() && !trips.hasTravelled(userId);
	}

	/** Uses somebody's code. A person counts as new once, whatever phone number they come back with on the same phone. */
	@Transactional
	public void claim(UUID userId, String typed) {
		limiter.hit("reward:claim:" + userId, properties.claimsPerUser());
		ProgrammesRecord campaign = campaign()
			.orElseThrow(() -> new ApiException(ErrorCode.INVALID_STATE, "problem.reward.noInvitations"));
		if (credits.referralOf(userId).isPresent()) {
			throw alreadyInvited();
		}
		if (!isNew(userId)) {
			throw new ApiException(ErrorCode.INVALID_STATE, "problem.reward.notNew", properties.claimWithin().toDays());
		}
		UUID inviter = credits.ownerOf(normalise(typed))
			.orElseThrow(() -> new ApiException(ErrorCode.NOT_FOUND, "problem.reward.unknownCode"));
		boolean invitedEachOther = credits.referralOf(inviter)
			.filter(referral -> referral.getInviterId().equals(userId))
			.isPresent();
		if (inviter.equals(userId) || invitedEachOther || accounts.shareDevice(inviter, userId)) {
			throw new ApiException(ErrorCode.INVALID_STATE, "problem.reward.ownCode");
		}
		boolean isFirst = credits.insert(new ReferralsRecord().setId(Ids.newId())
			.setProgrammeId(campaign.getId())
			.setInviterId(inviter)
			.setFriendId(userId)
			.setStatus("PENDING")
			.setCreatedAt(now()));
		if (!isFirst) {
			throw alreadyInvited();
		}
	}

	private static ApiException alreadyInvited() {
		return new ApiException(ErrorCode.INVALID_STATE, "problem.reward.alreadyInvited");
	}

	/** {@code condo 7kq2m} and {@code 7KQ2M} are as good as {@code CONDO-7KQ2M}. */
	static String normalise(String typed) {
		String letters = typed.toUpperCase(Locale.ROOT).replaceAll("[^A-Z0-9]", "");
		String prefix = PREFIX.replace("-", "");
		return PREFIX + (letters.length() > LENGTH && letters.startsWith(prefix) ? letters.substring(prefix.length())
				: letters);
	}

	/** After a ride of these passengers. */
	@Transactional(propagation = Propagation.MANDATORY)
	void ridden(Set<UUID> passengers, List<ProgrammesRecord> locked) {
		for (UUID passenger : passengers.stream().sorted().toList()) {
			credits.referralOf(passenger)
				.filter(referral -> "PENDING".equals(referral.getStatus()))
				.ifPresent(referral -> locked.stream()
					.filter(programme -> programme.getId().equals(referral.getProgrammeId()))
					.findFirst()
					.ifPresent(programme -> settle(referral, programme)));
		}
	}

	/** Those who rode often enough while the campaign was paused. */
	@Transactional(propagation = Propagation.MANDATORY)
	void settleWaiting(ProgrammesRecord locked) {
		for (ReferralsRecord referral : credits.pending(locked.getId())) {
			if (!settle(referral, locked)) {
				return;
			}
		}
	}

	/** Rides with the inviter at the wheel do not count. */
	int ridesMade(ReferralsRecord referral) {
		return trips.count(referral.getFriendId(), referral.getInviterId());
	}

	/** @return {@code false} when the budget is used up */
	private boolean settle(ReferralsRecord referral, ProgrammesRecord campaign) {
		if (ridesMade(referral) < campaign.getThreshold()) {
			return true;
		}
		long friend = campaign.getFriendAmountMinor();
		// Somebody who has reached the limit, or has left, gets nothing any more; the friend still does.
		long inviter = credits.code(referral.getInviterId()).isEmpty() ? 0
				: rideCredits.capped(campaign, referral.getInviterId(), campaign.getAmountMinor());
		if (!budget.spend(campaign, friend + inviter)) {
			return false;
		}
		Ref about = new Ref("REFERRAL", referral.getId());
		rideCredits.give(campaign, referral.getFriendId(), CreditSource.WAS_INVITED, about, friend);
		if (inviter > 0) {
			rideCredits.give(campaign, referral.getInviterId(), CreditSource.INVITED_SOMEBODY, about, inviter);
		}
		credits.rewarded(referral.getId(), now());
		return true;
	}

	private Instant now() {
		return clock.instant().truncatedTo(ChronoUnit.MICROS);
	}

}
