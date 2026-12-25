package com.condoride.api.identity.application;

import java.time.Clock;
import java.time.Duration;

import com.condoride.api.identity.infrastructure.OtpChallengeStore;
import com.condoride.api.identity.infrastructure.RefreshTokenStore;
import com.condoride.api.identity.infrastructure.StaffMfaChallengeStore;
import com.condoride.api.identity.infrastructure.StaffUserStore;
import org.quartz.DisallowConcurrentExecution;
import org.quartz.Job;
import org.quartz.JobExecutionContext;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Daily sign-in retention (technical design §20.3), 30 days each: deletes sign-in code records and staff MFA
 * challenges created before the cutoff, refresh-token families whose every token expired before it, and staff
 * sessions that expired before it. Rotated and revoked refresh tokens of a live family stay, because reuse
 * detection needs them.
 */
@DisallowConcurrentExecution
public class OtpPurgeJob implements Job {

	static final Duration RETENTION = Duration.ofDays(30);

	private static final Logger log = LoggerFactory.getLogger(OtpPurgeJob.class);

	private final OtpChallengeStore challenges;

	private final StaffMfaChallengeStore staffChallenges;

	private final RefreshTokenStore refreshTokens;

	private final StaffUserStore staff;

	private final Clock clock;

	OtpPurgeJob(OtpChallengeStore challenges, StaffMfaChallengeStore staffChallenges, RefreshTokenStore refreshTokens,
			StaffUserStore staff, Clock clock) {
		this.challenges = challenges;
		this.staffChallenges = staffChallenges;
		this.refreshTokens = refreshTokens;
		this.staff = staff;
		this.clock = clock;
	}

	@Override
	public void execute(JobExecutionContext context) {
		var cutoff = clock.instant().minus(RETENTION);
		int codes = challenges.purgeCreatedBefore(cutoff);
		int staffChallengesPurged = staffChallenges.purgeCreatedBefore(cutoff);
		int tokens = refreshTokens.purgeFamiliesExpiredBefore(cutoff);
		int sessions = staff.purgeSessionsExpiredBefore(cutoff);
		if (codes + staffChallengesPurged + tokens + sessions > 0) {
			log.info("Purged {} sign-in code records, {} staff MFA challenges, {} refresh tokens and {} staff sessions "
					+ "older than {} days", codes, staffChallengesPurged, tokens, sessions, RETENTION.toDays());
		}
	}

}
