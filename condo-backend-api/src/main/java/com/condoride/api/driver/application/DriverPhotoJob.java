package com.condoride.api.driver.application;

import org.quartz.DisallowConcurrentExecution;
import org.quartz.Job;
import org.quartz.JobExecutionContext;

/** Hourly: pictures of approved photos that are still missing ({@link DriverPhotos}). */
@DisallowConcurrentExecution
public class DriverPhotoJob implements Job {

	private final DriverPhotos photos;

	DriverPhotoJob(DriverPhotos photos) {
		this.photos = photos;
	}

	@Override
	public void execute(JobExecutionContext context) {
		photos.makeMissing();
	}

}
