package com.condoride.api.notification.application;

import java.time.Clock;

import com.condoride.api.notification.infrastructure.MessageStore;
import org.quartz.DisallowConcurrentExecution;
import org.quartz.Job;
import org.quartz.JobExecutionContext;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/** Daily: deletes messages older than {@code condoride.notification.retention} (database design §18). */
@DisallowConcurrentExecution
public class MessagePurgeJob implements Job {

	private static final Logger log = LoggerFactory.getLogger(MessagePurgeJob.class);

	private final MessageStore messages;

	private final NotificationProperties properties;

	private final Clock clock;

	MessagePurgeJob(MessageStore messages, NotificationProperties properties, Clock clock) {
		this.messages = messages;
		this.properties = properties;
		this.clock = clock;
	}

	@Override
	public void execute(JobExecutionContext context) {
		int purged = messages.purgeCreatedBefore(clock.instant().minus(properties.retention()));
		if (purged > 0) {
			log.info("Purged {} messages older than {} days", purged, properties.retention().toDays());
		}
	}

}
