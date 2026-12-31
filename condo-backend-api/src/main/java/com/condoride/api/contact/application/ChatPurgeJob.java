package com.condoride.api.contact.application;

import java.time.Clock;

import com.condoride.api.contact.infrastructure.ChatStore;
import org.quartz.DisallowConcurrentExecution;
import org.quartz.Job;
import org.quartz.JobExecutionContext;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/** Daily: conversations whose last message is older than the retention (database design §18). */
@DisallowConcurrentExecution
public class ChatPurgeJob implements Job {

	private static final Logger log = LoggerFactory.getLogger(ChatPurgeJob.class);

	private final ChatStore chats;

	private final ContactProperties properties;

	private final Clock clock;

	ChatPurgeJob(ChatStore chats, ContactProperties properties, Clock clock) {
		this.chats = chats;
		this.properties = properties;
		this.clock = clock;
	}

	@Override
	public void execute(JobExecutionContext context) {
		int purged = chats.purgeQuietSince(clock.instant().minus(properties.retention()));
		if (purged > 0) {
			log.info("Purged {} chat messages", purged);
		}
	}

}
