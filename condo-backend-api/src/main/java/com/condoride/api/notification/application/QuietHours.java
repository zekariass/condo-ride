package com.condoride.api.notification.application;

import java.time.Instant;
import java.time.LocalTime;
import java.time.ZonedDateTime;

import com.condoride.api.platform.time.TimeConfig;

import org.springframework.stereotype.Component;

/** Messages that can wait do not wake anybody up (technical design §16). */
@Component
class QuietHours {

	private final NotificationProperties properties;

	QuietHours(NotificationProperties properties) {
		this.properties = properties;
	}

	/**
	 * When a new message may go to a phone.
	 *
	 * @param urgentAt the departure it is about, or {@code null}
	 */
	Instant firstAttempt(NoticeType type, Instant now, Instant urgentAt) {
		Night night = night(now);
		return waits(type) && night != null && (urgentAt == null || !urgentAt.isBefore(night.urgentBefore()))
				? night.end() : now;
	}

	/**
	 * For a delivery that is due now: until when it waits after all, because it was meant for the evening and is late.
	 * One made during the night has already been judged, and one that is useless later in the morning is urgent.
	 *
	 * @return {@code null} to send it now
	 */
	Instant postponed(NoticeType type, Instant now, Instant createdAt, Instant expiresAt) {
		Night night = night(now);
		return waits(type) && night != null && createdAt.isBefore(night.start())
				&& !expiresAt.isBefore(night.urgentBefore()) ? night.end() : null;
	}

	/** The rest is about a ride somebody is part of, or about being allowed to drive. */
	private static boolean waits(NoticeType type) {
		return switch (type.category()) {
			case ROUTE_ALERT, NEWS -> true;
			case ACCOUNT -> type == NoticeType.DOCUMENT_EXPIRING || type == NoticeType.DOCUMENT_EXPIRED;
			case BOOKING, DRIVING, REMINDER -> false;
		};
	}

	private Night night(Instant now) {
		ZonedDateTime local = now.atZone(TimeConfig.ADDIS_ABABA);
		LocalTime time = local.toLocalTime();
		boolean evening = !time.isBefore(properties.quietFrom());
		if (!evening && !time.isBefore(properties.quietUntil())) {
			return null;
		}
		ZonedDateTime morning = evening ? local.plusDays(1) : local;
		return new Night(morning.minusDays(1).with(properties.quietFrom()).toInstant(),
				morning.with(properties.quietUntil()).toInstant(), morning.with(properties.urgentBefore()).toInstant());
	}

	private record Night(Instant start, Instant end, Instant urgentBefore) {
	}

}
