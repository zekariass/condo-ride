package com.condoride.api.ride.application;

import java.time.Clock;
import java.time.Instant;
import java.time.YearMonth;
import java.time.ZoneOffset;
import java.util.List;

import com.condoride.api.ride.infrastructure.RunStore;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.stereotype.Component;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * The monthly partitions of the location trail: made ahead at startup and daily, dropped once their last point is
 * older than the retention ({@code condoride.ride.run.trail-retention}).
 */
@Component
class LocationPartitions implements ApplicationRunner {

	private static final Logger log = LoggerFactory.getLogger(LocationPartitions.class);

	private final RunStore runs;

	private final RideRunProperties run;

	private final TransactionTemplate tx;

	private final Clock clock;

	LocationPartitions(RunStore runs, RideRunProperties run, TransactionTemplate tx, Clock clock) {
		this.runs = runs;
		this.run = run;
		this.tx = tx;
		this.clock = clock;
	}

	@Override
	public void run(ApplicationArguments args) {
		create();
	}

	/** Last month too: a phone may send points that are a day old. */
	void create() {
		YearMonth month = YearMonth.from(clock.instant().atZone(ZoneOffset.UTC));
		tx.executeWithoutResult(status -> runs
			.createPartitions(List.of(month.minusMonths(1), month, month.plusMonths(1), month.plusMonths(2))));
	}

	void maintain() {
		create();
		Instant oldest = clock.instant().minus(run.trailRetention());
		for (YearMonth month : runs.partitions()) {
			if (!month.plusMonths(1).atDay(1).atStartOfDay(ZoneOffset.UTC).toInstant().isAfter(oldest)) {
				runs.dropPartition(month);
				log.info("Location trail of {} dropped", month);
			}
		}
		runs.forgetEnded();
	}

}
