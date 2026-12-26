package com.condoride.api.passenger.application;

import java.util.UUID;

/** Somebody a user wants to be told when they call for help. The full number is for the user, the SMS and the safety desk. */
public record TrustedContact(UUID id, String name, String phone) {

	/** Never prints the person. */
	@Override
	public String toString() {
		return "TrustedContact[id=" + id + "]";
	}

}
