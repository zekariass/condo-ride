package com.condoride.api.booking.application;

import org.quartz.DisallowConcurrentExecution;
import org.quartz.Job;
import org.quartz.JobExecutionContext;

/** Every 30 seconds: seats of bookings that were not paid in time ({@link HoldExpiry}). */
@DisallowConcurrentExecution
public class HoldExpiryJob implements Job {

	private final HoldExpiry expiry;

	HoldExpiryJob(HoldExpiry expiry) {
		this.expiry = expiry;
	}

	@Override
	public void execute(JobExecutionContext context) {
		expiry.run(BookingStatus.HELD);
	}

}
