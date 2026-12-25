package com.condoride.api.driver.application;

import java.util.Collection;
import java.util.HashMap;
import java.util.Map;
import java.util.UUID;

import com.condoride.api.driver.infrastructure.DriverProfileStore;

import org.springframework.stereotype.Service;

/** What passengers see of a driver's name: the first name, as verified with the driver's documents. */
@Service
public class DriverNames {

	private final DriverProfileStore profiles;

	DriverNames(DriverProfileStore profiles) {
		this.profiles = profiles;
	}

	/** By driver id; unknown ids are left out. */
	public Map<UUID, String> firstNames(Collection<UUID> driverIds) {
		Map<UUID, String> names = new HashMap<>();
		profiles.findAll(driverIds).forEach(profile -> names.put(profile.userId(), profile.firstName()));
		return names;
	}

}
