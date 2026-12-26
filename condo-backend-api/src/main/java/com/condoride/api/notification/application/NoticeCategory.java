package com.condoride.api.notification.application;

/** What a user can turn off, and what they cannot (API specification §3.13). */
public enum NoticeCategory {

	BOOKING(false, true), DRIVING(false, true), ACCOUNT(false, true), ROUTE_ALERT(true, true), REMINDER(true, true),
	NEWS(true, false);

	private final boolean optional;

	private final boolean onByDefault;

	NoticeCategory(boolean optional, boolean onByDefault) {
		this.optional = optional;
		this.onByDefault = onByDefault;
	}

	public boolean optional() {
		return optional;
	}

	public boolean onByDefault() {
		return onByDefault;
	}

}
