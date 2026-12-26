package com.condoride.api.reward.application;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.UUID;
import java.util.function.Consumer;

import com.condoride.api.platform.time.TimeConfig;
import com.condoride.api.reward.infrastructure.CreditStore;
import com.condoride.api.reward.infrastructure.DriverRewardStore;
import com.condoride.api.reward.infrastructure.ProgrammeStore;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import org.springframework.stereotype.Component;

/** Ends what is over: free journeys and credit nobody used, and programmes after their last day. */
@Component
class RewardUpkeep {

	private static final Logger log = LoggerFactory.getLogger(RewardUpkeep.class);

	/** The rest waits an hour. */
	private static final int BATCH = 2_000;

	/** For the last rides of the last day, whose completion may still be on its way. */
	private static final Duration GRACE = Duration.ofHours(2);

	private final DriverRewardStore awards;

	private final CreditStore credits;

	private final ProgrammeStore programmes;

	private final DriverAwards driverAwards;

	private final RideCredits rideCredits;

	private final Programmes desk;

	private final Clock clock;

	RewardUpkeep(DriverRewardStore awards, CreditStore credits, ProgrammeStore programmes, DriverAwards driverAwards,
			RideCredits rideCredits, Programmes desk, Clock clock) {
		this.awards = awards;
		this.credits = credits;
		this.programmes = programmes;
		this.driverAwards = driverAwards;
		this.rideCredits = rideCredits;
		this.desk = desk;
		this.clock = clock;
	}

	void run() {
		Instant now = clock.instant();
		each("free journeys", awards.expired(now, BATCH), driverAwards::expire);
		each("credit", credits.expired(now, BATCH), rideCredits::expire);
		each("programme", programmes.over(LocalDate.ofInstant(now.minus(GRACE), TimeConfig.ADDIS_ABABA)), desk::endOver);
	}

	/** Each in its own transaction, so that one that fails does not keep the others. */
	private static void each(String what, List<UUID> ids, Consumer<UUID> end) {
		for (UUID id : ids) {
			try {
				end.accept(id);
			}
			catch (RuntimeException ex) {
				log.error("Could not end {} {}", what, id, ex);
			}
		}
	}

}
