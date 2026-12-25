package com.condoride.api.identity.infrastructure;

import java.time.Instant;
import java.util.UUID;

import com.condoride.api.platform.id.Ids;
import org.jooq.DSLContext;

import org.springframework.stereotype.Repository;

import static com.condoride.jooq.identity.Tables.USER_DEVICES;

@Repository
public class DeviceStore {

	private final DSLContext db;

	DeviceStore(DSLContext db) {
		this.db = db;
	}

	/** Inserts or updates the device; a null push token or app version keeps the stored value. */
	public void upsert(UUID userId, String deviceId, String platform, String pushToken, String appVersion, Instant now) {
		db.insertInto(USER_DEVICES)
			.set(USER_DEVICES.ID, Ids.newId())
			.set(USER_DEVICES.USER_ID, userId)
			.set(USER_DEVICES.DEVICE_ID, deviceId)
			.set(USER_DEVICES.PLATFORM, platform)
			.set(USER_DEVICES.PUSH_TOKEN, pushToken)
			.set(USER_DEVICES.APP_VERSION, appVersion)
			.set(USER_DEVICES.LAST_SEEN_AT, now)
			.onConflict(USER_DEVICES.USER_ID, USER_DEVICES.DEVICE_ID)
			.doUpdate()
			.set(USER_DEVICES.PLATFORM, platform)
			.set(USER_DEVICES.PUSH_TOKEN, org.jooq.impl.DSL.coalesce(org.jooq.impl.DSL.excluded(USER_DEVICES.PUSH_TOKEN),
					USER_DEVICES.PUSH_TOKEN))
			.set(USER_DEVICES.APP_VERSION, org.jooq.impl.DSL.coalesce(org.jooq.impl.DSL.excluded(USER_DEVICES.APP_VERSION),
					USER_DEVICES.APP_VERSION))
			.set(USER_DEVICES.LAST_SEEN_AT, now)
			.execute();
	}

}
