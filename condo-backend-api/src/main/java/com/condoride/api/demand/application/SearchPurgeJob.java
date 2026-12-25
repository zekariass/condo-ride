package com.condoride.api.demand.application;

import java.time.Clock;

import com.condoride.api.demand.infrastructure.SearchStore;
import org.quartz.DisallowConcurrentExecution;
import org.quartz.Job;
import org.quartz.JobExecutionContext;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/** Daily: deletes searches older than {@code condoride.demand.search-retention} (database design §18). */
@DisallowConcurrentExecution
public class SearchPurgeJob implements Job {

	private static final Logger log = LoggerFactory.getLogger(SearchPurgeJob.class);

	private final SearchStore searches;

	private final DemandProperties properties;

	private final Clock clock;

	SearchPurgeJob(SearchStore searches, DemandProperties properties, Clock clock) {
		this.searches = searches;
		this.properties = properties;
		this.clock = clock;
	}

	@Override
	public void execute(JobExecutionContext context) {
		int purged = searches.purgeCreatedBefore(clock.instant().minus(properties.searchRetention()));
		if (purged > 0) {
			log.info("Purged {} searches older than {} days", purged, properties.searchRetention().toDays());
		}
	}

}
