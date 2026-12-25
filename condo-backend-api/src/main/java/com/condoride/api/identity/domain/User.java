package com.condoride.api.identity.domain;

import java.util.List;
import java.util.UUID;

/** A rider/driver account (database design §3, {@code identity.users}). */
public record User(UUID id, String phoneE164, String firstName, String lastName, String preferredLanguage,
		TimeDisplay timeDisplay, CalendarDisplay calendarDisplay, Status status, int version, List<Role> roles) {

	public enum Role {
		PASSENGER, DRIVER
	}

	public enum Status {
		ACTIVE, RESTRICTED, SUSPENDED, CLOSED, PSEUDONYMISED;

		/** Restricted users may still sign in (for example to settle a balance); the others may not. */
		public boolean maySignIn() {
			return this == ACTIVE || this == RESTRICTED;
		}
	}

	public enum TimeDisplay {
		ETHIOPIAN, INTERNATIONAL
	}

	public enum CalendarDisplay {
		ETHIOPIAN, GREGORIAN
	}

	/** Display defaults for a new account, matching the app's defaults per language. */
	public static TimeDisplay defaultTimeDisplay(String language) {
		return "en".equals(language) ? TimeDisplay.INTERNATIONAL : TimeDisplay.ETHIOPIAN;
	}

	public static CalendarDisplay defaultCalendarDisplay(String language) {
		return "en".equals(language) ? CalendarDisplay.GREGORIAN : CalendarDisplay.ETHIOPIAN;
	}

}
