package com.condoride.api.driver.application;

import java.util.Collection;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;

import com.condoride.api.driver.domain.DriverProfile;
import com.condoride.api.driver.infrastructure.DriverProfileStore;
import com.condoride.api.identity.application.AccountDirectory;
import com.condoride.api.identity.application.AccountDirectory.Contact;

import org.springframework.stereotype.Service;

/** Drivers as staff of other departments see them: the full name and a masked phone number, nothing more. */
@Service
public class DriverDirectory {

	private final DriverProfileStore profiles;

	private final AccountDirectory accounts;

	DriverDirectory(DriverProfileStore profiles, AccountDirectory accounts) {
		this.profiles = profiles;
		this.accounts = accounts;
	}

	public Optional<DriverContact> find(UUID driverId) {
		return Optional.ofNullable(findAll(List.of(driverId)).get(driverId));
	}

	/** By driver id; ids that are not drivers are left out. */
	public Map<UUID, DriverContact> findAll(Collection<UUID> driverIds) {
		Map<UUID, DriverContact> found = new HashMap<>();
		if (driverIds.isEmpty()) {
			return found;
		}
		Map<UUID, Contact> contacts = accounts.contacts(driverIds);
		for (DriverProfile profile : profiles.findAll(driverIds)) {
			String phone = contacts.get(profile.userId()).phoneMasked();
			// Drivers without a name yet are shown by their masked number.
			found.put(profile.userId(),
					new DriverContact(profile.userId(), profile.fullName() == null ? phone : profile.fullName(), phone));
		}
		return found;
	}

	/**
	 * @param query part of the name, or at least the last 4 digits of the phone number
	 * @return ids that may include accounts that are not drivers
	 */
	public Set<UUID> matching(String query) {
		Set<UUID> ids = new HashSet<>(profiles.idsByName(query.strip()));
		ids.addAll(accounts.findByPhoneEnding(query));
		return ids;
	}

	public record DriverContact(UUID id, String name, String phoneMasked) {
	}

}
