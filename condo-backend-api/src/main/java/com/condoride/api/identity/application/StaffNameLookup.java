package com.condoride.api.identity.application;

import java.util.Collection;
import java.util.Map;
import java.util.UUID;

import com.condoride.api.admin.application.StaffNames;

import org.springframework.stereotype.Component;

/** Staff names for the admin module, which must not depend on this one. */
@Component
class StaffNameLookup implements StaffNames {

	private final AccountDirectory accounts;

	StaffNameLookup(AccountDirectory accounts) {
		this.accounts = accounts;
	}

	@Override
	public Map<UUID, String> fullNames(Collection<UUID> staffIds) {
		return accounts.staffNames(staffIds);
	}

}
