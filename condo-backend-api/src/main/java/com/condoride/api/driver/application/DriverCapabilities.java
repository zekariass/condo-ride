package com.condoride.api.driver.application;

import java.util.Collection;
import java.util.List;
import java.util.UUID;

import com.condoride.api.driver.domain.DriverStatus;
import com.condoride.api.driver.infrastructure.DriverProfileStore;
import com.condoride.api.identity.application.CapabilityProvider;

import org.springframework.stereotype.Service;

/**
 * Driver capabilities, evaluated on every call from the documents as they are now, so an expired document blocks
 * publishing from midnight in Addis Ababa, before the daily job has run (AC-22).
 */
@Service
public class DriverCapabilities implements CapabilityProvider {

	public static final String CAN_PUBLISH_RIDES = "CAN_PUBLISH_RIDES";

	private final DriverProfileStore profiles;

	private final Checklists checklists;

	DriverCapabilities(DriverProfileStore profiles, Checklists checklists) {
		this.profiles = profiles;
		this.checklists = checklists;
	}

	/** APPROVED, every required driver document in force, and an approved vehicle whose documents are in force. */
	public boolean canPublishRides(UUID userId) {
		return profiles.find(userId)
			.filter(profile -> profile.status() == DriverStatus.APPROVED)
			.map(checklists::of)
			.filter(Checklists.Checklist::mayPublish)
			.isPresent();
	}

	@Override
	public Collection<String> capabilitiesOf(UUID userId) {
		return canPublishRides(userId) ? List.of(CAN_PUBLISH_RIDES) : List.of();
	}

}
