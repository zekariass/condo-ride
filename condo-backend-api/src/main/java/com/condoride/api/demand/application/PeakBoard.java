package com.condoride.api.demand.application;

import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;

import com.condoride.api.demand.application.PeakDemand.Peak;
import com.condoride.api.platform.time.TimeConfig;

import org.springframework.stereotype.Component;

/**
 * The peak windows of today and tomorrow, for the many who open the app at the same time: counted at most once in
 * {@code condoride.demand.board-age} by each instance.
 */
@Component
class PeakBoard {

	private final PeakDemand demand;

	private final DemandProperties properties;

	private final Clock clock;

	private Counted last;

	PeakBoard(PeakDemand demand, DemandProperties properties, Clock clock) {
		this.demand = demand;
		this.properties = properties;
		this.clock = clock;
	}

	synchronized List<Peak> peaks() {
		Instant now = clock.instant();
		if (last == null || !now.isBefore(last.at().plus(properties.boardAge()))) {
			LocalDate today = LocalDate.ofInstant(now, TimeConfig.ADDIS_ABABA);
			last = new Counted(now, demand.between(today, today.plusDays(1)));
		}
		return last.peaks();
	}

	private record Counted(Instant at, List<Peak> peaks) {
	}

}
