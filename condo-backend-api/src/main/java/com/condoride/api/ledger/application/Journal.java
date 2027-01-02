package com.condoride.api.ledger.application;

import java.time.Instant;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;

import com.condoride.api.platform.money.Money;

/**
 * One business event to post. It cannot be built unless it balances.
 *
 * @param key derived from the event, so that it is posted once: {@code RIDE_COMPLETED:{rideId}:COMMISSION}
 * @param reverses the journal this one takes back, wholly or in part, or {@code null}
 * @param approvalId what two people agreed on, or {@code null}
 */
public record Journal(String type, String key, Ref about, UUID reverses, Instant occurredAt, Actor actor,
		UUID approvalId, List<Line> lines) {

	public Journal {
		Objects.requireNonNull(type, "type");
		Objects.requireNonNull(key, "key");
		Objects.requireNonNull(about, "about");
		Objects.requireNonNull(occurredAt, "occurredAt");
		Objects.requireNonNull(actor, "actor");
		lines = List.copyOf(lines);
		if (lines.size() < 2) {
			throw new IllegalArgumentException("a journal needs at least two lines: " + key);
		}
		Map<String, Long> sums = new HashMap<>();
		for (Line line : lines) {
			long amount = line.amount().amountMinor();
			sums.merge(line.amount().currency(), line.direction() == Direction.DEBIT ? amount : -amount, Math::addExact);
		}
		if (sums.values().stream().anyMatch(sum -> sum != 0)) {
			throw new IllegalArgumentException("debits and credits differ: " + key);
		}
	}

	/** The type and id of a business object, for example {@code RIDE}. */
	public record Ref(String type, UUID id) {

		public Ref {
			Objects.requireNonNull(type, "type");
			Objects.requireNonNull(id, "id");
		}

	}

	/** Who caused it; {@code id} is {@code null} for the system only. */
	public record Actor(String type, UUID id) {

		public static final Actor SYSTEM = new Actor("SYSTEM", null);

		public static Actor driver(UUID id) {
			return new Actor("DRIVER", Objects.requireNonNull(id));
		}

		public static Actor passenger(UUID id) {
			return new Actor("PASSENGER", Objects.requireNonNull(id));
		}

		public static Actor staff(UUID id) {
			return new Actor("STAFF", Objects.requireNonNull(id));
		}

	}

	/**
	 * @param ownerId the driver or passenger; {@code null} for an account of the platform
	 * @param about what this line is about if not the whole journal's subject, or {@code null}
	 */
	public record Line(LedgerAccount account, UUID ownerId, Direction direction, Money amount, Ref about) {

		public Line {
			if ((account.owner() == LedgerAccount.Owner.PLATFORM) != (ownerId == null)) {
				throw new IllegalArgumentException("account " + account.code() + " with the wrong kind of owner");
			}
			if (amount.amountMinor() <= 0) {
				throw new IllegalArgumentException("a line needs an amount above zero");
			}
		}

	}

	/** Collects lines; an amount of zero adds none, and the owner is left out for accounts of the platform. */
	public static final class Lines {

		private final List<Line> lines = new ArrayList<>();

		private final UUID ownerId;

		/** @param ownerId of every account that is not the platform's */
		public Lines(UUID ownerId) {
			this.ownerId = ownerId;
		}

		public Lines debit(LedgerAccount account, Money amount) {
			return add(account, Direction.DEBIT, amount, null);
		}

		public Lines credit(LedgerAccount account, Money amount) {
			return add(account, Direction.CREDIT, amount, null);
		}

		public Lines debit(LedgerAccount account, Money amount, Ref about) {
			return add(account, Direction.DEBIT, amount, about);
		}

		public Lines credit(LedgerAccount account, Money amount, Ref about) {
			return add(account, Direction.CREDIT, amount, about);
		}

		private Lines add(LedgerAccount account, Direction direction, Money amount, Ref about) {
			if (!amount.isZero()) {
				lines.add(new Line(account, account.owner() == LedgerAccount.Owner.PLATFORM ? null : ownerId, direction,
						amount, about));
			}
			return this;
		}

		public List<Line> list() {
			return List.copyOf(lines);
		}

	}

}
