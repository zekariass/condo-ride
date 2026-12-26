package com.condoride.api.safety.application;

import java.time.Clock;

import com.condoride.api.safety.infrastructure.IncidentStore;
import com.condoride.api.safety.infrastructure.ShareLinkStore;
import org.quartz.DisallowConcurrentExecution;
import org.quartz.Job;
import org.quartz.JobExecutionContext;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/** Daily: links that ended long ago, and phone numbers of trusted contacts who were told (database design §18). */
@DisallowConcurrentExecution
public class SafetyPurgeJob implements Job {

	private static final Logger log = LoggerFactory.getLogger(SafetyPurgeJob.class);

	private final ShareLinkStore links;

	private final IncidentStore incidents;

	private final SafetyProperties properties;

	private final Clock clock;

	SafetyPurgeJob(ShareLinkStore links, IncidentStore incidents, SafetyProperties properties, Clock clock) {
		this.links = links;
		this.incidents = incidents;
		this.properties = properties;
		this.clock = clock;
	}

	@Override
	public void execute(JobExecutionContext context) {
		int purgedLinks = links.purgeExpiredBefore(clock.instant().minus(properties.linkRetention()));
		int purgedTexts = incidents.purgeTextsCreatedBefore(clock.instant().minus(properties.textRetention()));
		if (purgedLinks + purgedTexts > 0) {
			log.info("Purged {} trip links and {} texts of calls for help", purgedLinks, purgedTexts);
		}
	}

}
