package com.condoride.api.identity.infrastructure;

import java.time.Instant;
import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.function.Function;

import com.condoride.api.platform.id.Ids;
import org.jooq.DSLContext;

import org.springframework.stereotype.Repository;

import static com.condoride.jooq.identity.Tables.USER_DEVICES;
import static org.jooq.impl.DSL.coalesce;
import static org.jooq.impl.DSL.excluded;
import static org.jooq.impl.DSL.inline;

@Repository
public class DeviceStore {

	private final DSLContext db;

	DeviceStore(DSLContext db) {
		this.db = db;
	}

	/**
	 * Inserts or updates the device; a null push token or app version keeps the stored value, an empty token removes
	 * it. A new token is taken away from whichever account or device had it.
	 */
	public void upsert(UUID userId, String deviceId, String platform, String pushToken, String appVersion, Instant now) {
		if (pushToken != null && !pushToken.isEmpty()) {
			// Two accounts registering the same token at the same moment: one after the other, and the last one has it.
			db.execute("SELECT pg_advisory_xact_lock(hashtextextended(?, 0))", "identity.push-token:" + pushToken);
			db.update(USER_DEVICES)
				.setNull(USER_DEVICES.PUSH_TOKEN)
				.where(USER_DEVICES.PUSH_TOKEN.eq(pushToken))
				.and(USER_DEVICES.USER_ID.ne(userId).or(USER_DEVICES.DEVICE_ID.ne(deviceId)))
				.execute();
		}
		db.insertInto(USER_DEVICES)
			.set(USER_DEVICES.ID, Ids.newId())
			.set(USER_DEVICES.USER_ID, userId)
			.set(USER_DEVICES.DEVICE_ID, deviceId)
			.set(USER_DEVICES.PLATFORM, platform)
			.set(USER_DEVICES.PUSH_TOKEN, "".equals(pushToken) ? null : pushToken)
			.set(USER_DEVICES.APP_VERSION, appVersion)
			.set(USER_DEVICES.LAST_SEEN_AT, now)
			.onConflict(USER_DEVICES.USER_ID, USER_DEVICES.DEVICE_ID)
			.doUpdate()
			.set(USER_DEVICES.PLATFORM, platform)
			.set(USER_DEVICES.PUSH_TOKEN, "".equals(pushToken) ? inline((String) null)
					: coalesce(excluded(USER_DEVICES.PUSH_TOKEN), USER_DEVICES.PUSH_TOKEN))
			.set(USER_DEVICES.APP_VERSION, coalesce(excluded(USER_DEVICES.APP_VERSION), USER_DEVICES.APP_VERSION))
			.set(USER_DEVICES.LAST_SEEN_AT, now)
			.execute();
	}

	/** The app on this device has just talked to us. */
	public void seen(UUID userId, String deviceId, Instant now) {
		db.update(USER_DEVICES)
			.set(USER_DEVICES.LAST_SEEN_AT, now)
			.where(USER_DEVICES.USER_ID.eq(userId))
			.and(USER_DEVICES.DEVICE_ID.eq(deviceId))
			.execute();
	}

	/** Signed out: no more messages to this device. */
	public void removeToken(UUID userId, String deviceId) {
		db.update(USER_DEVICES)
			.setNull(USER_DEVICES.PUSH_TOKEN)
			.where(USER_DEVICES.USER_ID.eq(userId))
			.and(USER_DEVICES.DEVICE_ID.eq(deviceId))
			.execute();
	}

	/** Only while the device still has this token. */
	public void removeToken(UUID userId, String deviceId, String pushToken) {
		db.update(USER_DEVICES)
			.setNull(USER_DEVICES.PUSH_TOKEN)
			.where(USER_DEVICES.USER_ID.eq(userId))
			.and(USER_DEVICES.DEVICE_ID.eq(deviceId))
			.and(USER_DEVICES.PUSH_TOKEN.eq(pushToken))
			.execute();
	}

	/** By user id. */
	public <T> Map<UUID, List<T>> withPushToken(Collection<UUID> userIds, Function<DeviceRow, T> mapper) {
		return db.selectFrom(USER_DEVICES)
			.where(USER_DEVICES.USER_ID.in(userIds))
			.and(USER_DEVICES.PUSH_TOKEN.isNotNull())
			.orderBy(USER_DEVICES.ID)
			.fetchGroups(USER_DEVICES.USER_ID, row -> mapper
				.apply(new DeviceRow(row.getDeviceId(), row.getPlatform(), row.getPushToken(), row.getLastSeenAt())));
	}

	public record DeviceRow(String deviceId, String platform, String pushToken, Instant lastSeenAt) {

		/** Never print the token. */
		@Override
		public String toString() {
			return "DeviceRow[platform=" + platform + "]";
		}

	}

	/** No more messages to any device. */
	public void removeTokens(UUID userId) {
		db.update(USER_DEVICES).setNull(USER_DEVICES.PUSH_TOKEN).where(USER_DEVICES.USER_ID.eq(userId)).execute();
	}

	public void deleteOf(UUID userId) {
		db.deleteFrom(USER_DEVICES).where(USER_DEVICES.USER_ID.eq(userId)).execute();
	}

}
