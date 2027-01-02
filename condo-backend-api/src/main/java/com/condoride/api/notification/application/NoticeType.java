package com.condoride.api.notification.application;

import static com.condoride.api.notification.application.NoticeCategory.ACCOUNT;
import static com.condoride.api.notification.application.NoticeCategory.BOOKING;
import static com.condoride.api.notification.application.NoticeCategory.DRIVING;
import static com.condoride.api.notification.application.NoticeCategory.REMINDER;
import static com.condoride.api.notification.application.NoticeCategory.ROUTE_ALERT;

/** What a message is about (API specification §3.13). The texts are {@code notify.<name>.*} in the message bundles. */
public enum NoticeType {

	BOOKING_CONFIRMED(BOOKING, true),
	JOIN_ACCEPTED(BOOKING, true),
	/** Accepted, and now to be paid online. */
	JOIN_PAY_NOW(BOOKING, true),
	JOIN_DECLINED(BOOKING, false),
	JOIN_EXPIRED(BOOKING, false),
	SEAT_NOT_PAID(BOOKING, false),
	MONEY_BACK(BOOKING, false),
	MONEY_SENT(BOOKING, false),
	RIDE_CANCELLED(BOOKING, true),
	RIDE_NOT_OPERATED(BOOKING, true),
	CHAT_FROM_DRIVER(BOOKING, false),
	DRIVER_ARRIVING(BOOKING, true),
	DRIVER_HERE(BOOKING, true),

	JOIN_REQUESTED(DRIVING, false),
	SEAT_BOOKED(DRIVING, false),
	SEAT_CANCELLED(DRIVING, false),
	RIDE_NOT_OPERATED_DRIVER(DRIVING, false),
	CHAT_FROM_PASSENGER(DRIVING, false),

	REPEAT_STARTED(BOOKING, false),
	REPEAT_DAYS_MISSED(BOOKING, false),
	REPEAT_PAUSED_NO_SHOWS(BOOKING, false),
	REPEAT_PAUSED_CHANGED(BOOKING, false),
	REPEAT_ENDED(BOOKING, false),
	REPEAT_SEAT_BOOKED(DRIVING, false),
	REPEAT_SEAT_ENDED(DRIVING, false),

	DRIVER_APPROVED(ACCOUNT, false),
	DRIVER_CHANGES_REQUESTED(ACCOUNT, false),
	DRIVER_REJECTED(ACCOUNT, false),
	DRIVER_SUSPENDED(ACCOUNT, false),
	DOCUMENT_REJECTED(ACCOUNT, false),
	DOCUMENT_EXPIRING(ACCOUNT, false),
	DOCUMENT_EXPIRED(ACCOUNT, false),
	CASH_PAUSED(ACCOUNT, false),
	CASH_RESTORED(ACCOUNT, false),
	SUPPORT_ANSWERED(ACCOUNT, false),
	SUPPORT_CLOSED(ACCOUNT, false),
	REWARD_MONEY(ACCOUNT, false),
	REWARD_FREE_JOURNEYS(ACCOUNT, false),
	CREDIT_FOR_RIDE(ACCOUNT, false),
	CREDIT_FOR_INVITATION(ACCOUNT, false),

	ROUTE_ALERT_MATCHED(ROUTE_ALERT, true),

	RIDES_TOMORROW(REMINDER, false),
	LEAVE_NOW(REMINDER, false),
	TRIPS_TOMORROW(REMINDER, false);

	private final NoticeCategory category;

	private final boolean smsFallback;

	NoticeType(NoticeCategory category, boolean smsFallback) {
		this.category = category;
		this.smsFallback = smsFallback;
	}

	public NoticeCategory category() {
		return category;
	}

	/** Goes out by SMS when no device of the user can be reached. */
	public boolean smsFallback() {
		return smsFallback;
	}

}
