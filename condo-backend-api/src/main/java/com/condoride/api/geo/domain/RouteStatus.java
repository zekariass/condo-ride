package com.condoride.api.geo.domain;

/**
 * Lifecycle of a registered route: DRAFT → ACTIVE (needs a version), ACTIVE ↔ PAUSED, and any status → RETIRED,
 * which is final.
 */
public enum RouteStatus {

	DRAFT, ACTIVE, PAUSED, RETIRED;

	/** Whether a route in this status may move to {@code target}; staying in the same status is always allowed. */
	public boolean canMoveTo(RouteStatus target) {
		if (target == this) {
			return true;
		}
		return switch (this) {
			case DRAFT -> target == ACTIVE || target == RETIRED;
			case ACTIVE -> target == PAUSED || target == RETIRED;
			case PAUSED -> target == ACTIVE || target == RETIRED;
			case RETIRED -> false;
		};
	}

	/** Only activation needs a route version (ordered locations) to exist. */
	public boolean needsVersion() {
		return this == ACTIVE;
	}

}
