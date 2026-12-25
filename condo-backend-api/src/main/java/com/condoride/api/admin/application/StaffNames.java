package com.condoride.api.admin.application;

import java.util.Collection;
import java.util.Map;
import java.util.UUID;

/** Who the staff members in a request are. Identity implements it, because this module must not depend on identity. */
public interface StaffNames {

	/** Full names by staff id; unknown ids are left out. */
	Map<UUID, String> fullNames(Collection<UUID> staffIds);

}
