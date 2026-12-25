package com.condoride.api.booking.application;

import org.quartz.DisallowConcurrentExecution;
import org.quartz.Job;
import org.quartz.JobExecutionContext;

/** Every 15 seconds: seats of requests to join that the driver did not answer in time ({@link HoldExpiry}). */
@DisallowConcurrentExecution
public class DriverResponseExpiryJob implements Job {

	private final HoldExpiry expiry;

	DriverResponseExpiryJob(HoldExpiry expiry) {
		this.expiry = expiry;
	}

	@Override
	public void execute(JobExecutionContext context) {
		expiry.run(BookingStatus.PENDING_DRIVER_APPROVAL);
	}

}
