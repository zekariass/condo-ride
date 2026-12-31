package com.condoride.api.notification.infrastructure;

import java.time.Instant;
import java.util.Collection;
import java.util.List;
import java.util.UUID;

import com.condoride.api.notification.application.NoticeType;
import com.condoride.api.platform.id.Ids;
import org.jooq.Condition;
import org.jooq.DSLContext;
import org.jooq.Record;

import org.springframework.stereotype.Repository;

import static com.condoride.api.notification.infrastructure.MessageStore.KNOWN_TYPES;
import static com.condoride.jooq.notification.Tables.DELIVERIES;
import static com.condoride.jooq.notification.Tables.MESSAGES;
import static org.jooq.impl.DSL.min;
import static org.jooq.impl.DSL.noCondition;
import static org.jooq.impl.DSL.row;

/**
 * What goes to phones. A delivery is claimed by counting the attempt and moving {@code next_attempt_at} past the lease.
 * Whoever records an outcome names the attempt, so one that took longer than its lease changes nothing any more.
 */
@Repository
public class DeliveryStore {

	private static final String PENDING = "PENDING";

	private final DSLContext db;

	DeliveryStore(DSLContext db) {
		this.db = db;
	}

	/** @param deviceId for a push, {@code null} for an SMS */
	public void insert(UUID messageId, String deviceId, Instant due, Instant expiresAt, Instant now) {
		db.insertInto(DELIVERIES)
			.set(DELIVERIES.ID, Ids.newId())
			.set(DELIVERIES.MESSAGE_ID, messageId)
			.set(DELIVERIES.CHANNEL, (deviceId == null ? Channel.SMS : Channel.PUSH).name())
			.set(DELIVERIES.DEVICE_ID, deviceId)
			.set(DELIVERIES.STATUS, PENDING)
			.set(DELIVERIES.NEXT_ATTEMPT_AT, due)
			.set(DELIVERIES.EXPIRES_AT, expiresAt)
			.set(DELIVERIES.CREATED_AT, now)
			.execute();
	}

	/** Locks what is due, the longest waiting first, and skips what another instance has locked. */
	public List<Delivery> lockDue(Channel channel, Instant now, int limit) {
		return db.select()
			.from(DELIVERIES)
			.join(MESSAGES)
			.on(MESSAGES.ID.eq(DELIVERIES.MESSAGE_ID))
			.where(DELIVERIES.STATUS.eq(PENDING))
			.and(DELIVERIES.NEXT_ATTEMPT_AT.le(now))
			.and(DELIVERIES.CHANNEL.eq(channel.name()))
			.and(MESSAGES.TYPE.in(KNOWN_TYPES))
			.orderBy(DELIVERIES.NEXT_ATTEMPT_AT, DELIVERIES.ID)
			.limit(limit)
			.forUpdate()
			.of(DELIVERIES)
			.skipLocked()
			.fetch(DeliveryStore::delivery);
	}

	/** When the delivery that waits longest should have been sent, or {@code null} when none is late. */
	public Instant oldestDue(Instant now) {
		return db.select(min(DELIVERIES.NEXT_ATTEMPT_AT))
			.from(DELIVERIES)
			.join(MESSAGES)
			.on(MESSAGES.ID.eq(DELIVERIES.MESSAGE_ID))
			.where(DELIVERIES.STATUS.eq(PENDING))
			.and(DELIVERIES.NEXT_ATTEMPT_AT.le(now))
			.and(MESSAGES.TYPE.in(KNOWN_TYPES))
			.fetchSingle()
			.value1();
	}

	/** Counts an attempt; nobody else tries before {@code leaseEnd}. */
	public void claim(UUID id, Instant leaseEnd) {
		db.update(DELIVERIES)
			.set(DELIVERIES.ATTEMPTS, DELIVERIES.ATTEMPTS.plus(1))
			.set(DELIVERIES.NEXT_ATTEMPT_AT, leaseEnd)
			.where(DELIVERIES.ID.eq(id))
			.execute();
	}

	public void postpone(UUID id, Instant until) {
		db.update(DELIVERIES).set(DELIVERIES.NEXT_ATTEMPT_AT, until).where(DELIVERIES.ID.eq(id)).execute();
	}

	/** @param providerRef to ask for a receipt, or {@code null} */
	public boolean sent(Delivery claimed, String providerRef, Integer smsSegments, Instant now) {
		return db.update(DELIVERIES)
			.set(DELIVERIES.STATUS, "SENT")
			.set(DELIVERIES.PROVIDER_REF, providerRef)
			.set(DELIVERIES.SMS_SEGMENTS, smsSegments == null ? null : smsSegments.shortValue())
			.set(DELIVERIES.SENT_AT, now)
			.setNull(DELIVERIES.ERROR_CODE)
			.where(stillClaimed(claimed))
			.execute() == 1;
	}

	/** @param status FAILED or EXPIRED */
	public boolean end(Delivery claimed, String status, String errorCode) {
		return db.update(DELIVERIES)
			.set(DELIVERIES.STATUS, status)
			.set(DELIVERIES.ERROR_CODE, errorCode)
			.where(stillClaimed(claimed))
			.execute() == 1;
	}

	public void retry(Delivery claimed, String errorCode, Instant next) {
		db.update(DELIVERIES)
			.set(DELIVERIES.ERROR_CODE, errorCode)
			.set(DELIVERIES.NEXT_ATTEMPT_AT, next)
			.where(stillClaimed(claimed))
			.execute();
	}

	/** It was never tried, so the attempt does not count. */
	public void giveBack(Delivery claimed, Instant next) {
		db.update(DELIVERIES)
			.set(DELIVERIES.ATTEMPTS, DELIVERIES.ATTEMPTS.minus(1))
			.set(DELIVERIES.NEXT_ATTEMPT_AT, next)
			.where(stillClaimed(claimed))
			.execute();
	}

	private static Condition stillClaimed(Delivery claimed) {
		return DELIVERIES.ID.eq(claimed.id())
			.and(DELIVERIES.STATUS.eq(PENDING))
			.and(DELIVERIES.ATTEMPTS.eq((short) claimed.attempts()));
	}

	// ------------------------------------------------------------------------------------------------ SMS

	/** One transaction at a time decides about SMS for this message. */
	public void lockMessage(UUID messageId) {
		db.select(MESSAGES.ID).from(MESSAGES).where(MESSAGES.ID.eq(messageId)).forUpdate().fetch();
	}

	public boolean hasSms(UUID messageId) {
		return db.fetchExists(DELIVERIES,
				DELIVERIES.MESSAGE_ID.eq(messageId).and(DELIVERIES.CHANNEL.eq(Channel.SMS.name())));
	}

	/** A push to one of these devices has arrived as far as we know, or still can. */
	public boolean pushMayArrive(UUID messageId, Collection<String> deviceIds) {
		return db.fetchExists(DELIVERIES,
				DELIVERIES.MESSAGE_ID.eq(messageId)
					.and(DELIVERIES.CHANNEL.eq(Channel.PUSH.name()))
					.and(DELIVERIES.STATUS.in(PENDING, "SENT"))
					.and(DELIVERIES.DEVICE_ID.in(deviceIds)));
	}

	/** One transaction at a time counts the SMS of a user; until the transaction ends. */
	public void lockSmsCount(UUID userId) {
		db.execute("SELECT pg_advisory_xact_lock(hashtextextended(?, 0))", "notification.sms:" + userId);
	}

	/**
	 * Sent since then, or being tried.
	 *
	 * @param category only of this one, or {@code null}
	 */
	public int smsSince(UUID userId, String category, Instant since) {
		return db.fetchCount(db.select(DELIVERIES.ID)
			.from(DELIVERIES)
			.join(MESSAGES)
			.on(MESSAGES.ID.eq(DELIVERIES.MESSAGE_ID))
			.where(MESSAGES.USER_ID.eq(userId))
			.and(category == null ? noCondition() : MESSAGES.CATEGORY.eq(category))
			.and(DELIVERIES.CHANNEL.eq(Channel.SMS.name()))
			.and(DELIVERIES.SENT_AT.ge(since).or(DELIVERIES.STATUS.eq(PENDING).and(DELIVERIES.ATTEMPTS.gt((short) 0)))));
	}

	// ------------------------------------------------------------------------------------------------ receipts

	/** Pushes sent in this time whose receipt has not been read, oldest first. @param after the last one, or {@code null} */
	public List<Delivery> withoutReceipt(Instant from, Instant to, Delivery after, int limit) {
		return db.select()
			.from(DELIVERIES)
			.join(MESSAGES)
			.on(MESSAGES.ID.eq(DELIVERIES.MESSAGE_ID))
			.where(DELIVERIES.STATUS.eq("SENT"))
			.and(DELIVERIES.CHANNEL.eq(Channel.PUSH.name()))
			.and(DELIVERIES.PROVIDER_REF.isNotNull())
			.and(DELIVERIES.SENT_AT.between(from, to))
			.and(MESSAGES.TYPE.in(KNOWN_TYPES))
			.and(after == null ? noCondition() : row(DELIVERIES.SENT_AT, DELIVERIES.ID).gt(after.sentAt(), after.id()))
			.orderBy(DELIVERIES.SENT_AT, DELIVERIES.ID)
			.limit(limit)
			.fetch(DeliveryStore::delivery);
	}

	/**
	 * @param errorCode why it did not arrive after all, or {@code null} if it did
	 * @return {@code false} when somebody else has read the receipt
	 */
	public boolean receiptRead(Delivery sent, String errorCode) {
		return db.update(DELIVERIES)
			.setNull(DELIVERIES.PROVIDER_REF)
			.set(DELIVERIES.STATUS, errorCode == null ? "SENT" : "FAILED")
			.set(DELIVERIES.ERROR_CODE, errorCode)
			.where(DELIVERIES.ID.eq(sent.id()))
			.and(DELIVERIES.PROVIDER_REF.eq(sent.providerRef()))
			.execute() == 1;
	}

	private static Delivery delivery(Record row) {
		return new Delivery(row.get(DELIVERIES.ID), row.get(DELIVERIES.MESSAGE_ID), row.get(MESSAGES.USER_ID),
				NoticeType.valueOf(row.get(MESSAGES.TYPE)), row.get(MESSAGES.PARAMS).data(),
				row.get(MESSAGES.TARGET) == null ? null : row.get(MESSAGES.TARGET).data(), row.get(MESSAGES.CREATED_AT),
				Channel.valueOf(row.get(DELIVERIES.CHANNEL)), row.get(DELIVERIES.DEVICE_ID),
				row.get(DELIVERIES.ATTEMPTS), row.get(DELIVERIES.EXPIRES_AT), row.get(DELIVERIES.PROVIDER_REF),
				row.get(DELIVERIES.SENT_AT));
	}

	public enum Channel {

		PUSH, SMS

	}

	/**
	 * @param params and {@code target}: JSON of the message
	 * @param messageAt when the message was created
	 * @param attempts including the one that is running
	 */
	public record Delivery(UUID id, UUID messageId, UUID userId, NoticeType type, String params, String target,
			Instant messageAt, Channel channel, String deviceId, int attempts, Instant expiresAt, String providerRef,
			Instant sentAt) {

		public Delivery claimed() {
			return new Delivery(id, messageId, userId, type, params, target, messageAt, channel, deviceId, attempts + 1,
					expiresAt, providerRef, sentAt);
		}

	}

}
