package com.condoride.api.notification.application;

import java.time.Instant;
import java.util.Map;
import java.util.UUID;

import com.condoride.api.platform.money.Money;

/**
 * A message to one user. It is written down as parameters and becomes text only when it is read or sent, in the user's
 * language and time display. Never put a phone number, a PIN, a plate or anything a person typed into it.
 *
 * @param params by the name used in the texts, for example {@code {at}} or {@code {from}}
 * @param target what a tap opens, or {@code null}
 * @param dedupeKey the same key is stored once: build it from the event's id and the user
 * @param usefulUntil no push or SMS after this; {@code null} for the default of the type
 * @param urgentAt when it matters (a departure): decides whether quiet hours apply; {@code null} if nothing is near
 */
public record Notice(NoticeType type, UUID userId, Map<String, Param> params, Target target, String dedupeKey,
		Instant usefulUntil, Instant urgentAt) {

	public sealed interface Param {
	}

	/** A name that exists in both languages. */
	public record Name(String en, String am) implements Param {
	}

	/** Shown as day and time in Addis Ababa, the way the user reads time. */
	public record At(Instant value) implements Param {
	}

	public record Count(int value) implements Param {
	}

	public record Amount(Money value) implements Param {
	}

	/** The same in every language: a booking code. */
	public record Code(String value) implements Param {
	}

	/** One of a fixed set, translated under {@code notify.word.<key>}: a document type. */
	public record Word(String key) implements Param {
	}

	/** @param query further members, for example {@code pickup}; may be empty */
	public record Target(TargetKind kind, UUID id, Map<String, String> query) {
	}

	public enum TargetKind {

		BOOKING, RIDE, SAVED_ROUTE, RECURRING_BOOKING, DRIVER_RIDE, DRIVER_APPLICATION, DRIVER_WALLET, SUPPORT_CASE,
		DRIVER_REWARDS, RIDE_CREDIT, CHAT

	}

}
