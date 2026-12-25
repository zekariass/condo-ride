package com.condoride.api.driver.domain;

import static com.condoride.api.driver.domain.OwnerType.DRIVER;
import static com.condoride.api.driver.domain.OwnerType.VEHICLE;

/** Verification documents (product requirements §9.3) and what must be entered with each. */
public enum DocumentType {

	PHOTO(DRIVER, false, false),
	NATIONAL_ID(DRIVER, false, true),
	DRIVING_LICENCE(DRIVER, true, true),
	OPERATING_LICENCE(DRIVER, true, false),
	LIBRE(VEHICLE, false, false),
	BOLO_INSPECTION(VEHICLE, true, false),
	THIRD_PARTY_INSURANCE(VEHICLE, true, false),
	VEHICLE_PHOTO(VEHICLE, false, false),
	/** Required only from drivers who do not own the vehicle, and given to one driver ({@link #personal}). */
	OWNER_AUTHORISATION(VEHICLE, true, false);

	private final OwnerType ownerType;

	private final boolean expiryRequired;

	private final boolean numberRequired;

	DocumentType(OwnerType ownerType, boolean expiryRequired, boolean numberRequired) {
		this.ownerType = ownerType;
		this.expiryRequired = expiryRequired;
		this.numberRequired = numberRequired;
	}

	public OwnerType ownerType() {
		return ownerType;
	}

	public boolean expiryRequired() {
		return expiryRequired;
	}

	/** Belongs to a vehicle and one driver, not to everyone who drives it. */
	public boolean personal() {
		return this == OWNER_AUTHORISATION;
	}

	/** These numbers identify the person: they are hashed and must be unique across drivers. */
	public boolean numberRequired() {
		return numberRequired;
	}

}
