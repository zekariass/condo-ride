package com.condoride.api.driver.application;

import java.time.Instant;
import java.util.Collection;
import java.util.List;
import java.util.UUID;

import com.condoride.api.driver.infrastructure.DriverProfileStore;

import org.springframework.stereotype.Service;

/**
 * Drivers as the authorities may see them. The number of a licence is not kept in readable form, and phone numbers are
 * not part of it.
 */
@Service
public class DriverRegister {

	private final DriverProfileStore profiles;

	DriverRegister(DriverProfileStore profiles) {
		this.profiles = profiles;
	}

	/** Ids that are not drivers are left out. */
	public List<Entry> of(Collection<UUID> driverIds) {
		return driverIds.isEmpty() ? List.of() : profiles.findAll(driverIds)
			.stream()
			.map(profile -> new Entry(profile.userId(), profile.fullName(), profile.operatorType(), profile.licenceGrade(),
					profile.status().name(), profile.approvedAt()))
			.toList();
	}

	/** @param status now, for example {@code APPROVED} or {@code SUSPENDED} */
	public record Entry(UUID id, String name, String operatorType, String licenceGrade, String status,
			Instant approvedAt) {
	}

}
