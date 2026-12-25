package com.condoride.api.identity.application;

import java.time.Duration;
import java.time.Instant;
import java.util.UUID;
import java.util.concurrent.ThreadLocalRandom;

import com.condoride.api.IntegrationTest;
import com.condoride.api.identity.infrastructure.RefreshTokenStore;
import org.jooq.DSLContext;
import org.junit.jupiter.api.Test;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.config.AutowireCapableBeanFactory;

import static com.condoride.jooq.identity.Tables.REFRESH_TOKENS;
import static com.condoride.jooq.identity.Tables.STAFF_SESSIONS;
import static org.assertj.core.api.Assertions.assertThat;

/** Retention of sign-in records (technical design §20.3). */
@IntegrationTest
class OtpPurgeJobTests {

	@Autowired
	DSLContext db;

	@Autowired
	RefreshTokenStore refreshTokens;

	@Autowired
	AutowireCapableBeanFactory beans;

	@Test
	void refreshTokenFamiliesAndStaffSessionsAreKeptForThirtyDaysAfterExpiry() {
		Instant now = Instant.now();
		UUID user = UUID.randomUUID();
		db.execute("INSERT INTO identity.users (id, phone_e164) VALUES (?, ?)", user,
				"+2519" + ThreadLocalRandom.current().nextInt(10_000_000, 99_999_999));

		// Long dead: both tokens expired 40 days ago.
		UUID deadFamily = UUID.randomUUID();
		UUID deadOld = token(user, deadFamily, now.minus(Duration.ofDays(40)));
		UUID deadNew = token(user, deadFamily, now.minus(Duration.ofDays(40)));
		refreshTokens.markRotated(deadOld, deadNew, now.minus(Duration.ofDays(70)));
		// Alive: an old rotated token stays for reuse detection while its successor is valid.
		UUID liveFamily = UUID.randomUUID();
		UUID liveOld = token(user, liveFamily, now.minus(Duration.ofDays(40)));
		UUID liveNew = token(user, liveFamily, now.plus(Duration.ofDays(10)));
		refreshTokens.markRotated(liveOld, liveNew, now.minus(Duration.ofDays(50)));
		// Expired recently: still inside the 30 days.
		UUID recent = token(user, UUID.randomUUID(), now.minus(Duration.ofDays(10)));

		UUID staff = UUID.randomUUID();
		db.execute("INSERT INTO identity.staff_users (id, email, full_name, password_hash, status) "
				+ "VALUES (?, ?, 'Test Staff', 'x', 'ACTIVE')", staff, "staff-" + staff + "@test.condoride.et");
		UUID oldSession = session(staff, now.minus(Duration.ofDays(40)));
		UUID recentSession = session(staff, now.minus(Duration.ofDays(10)));

		beans.createBean(OtpPurgeJob.class).execute(null);

		assertThat(db.fetch(REFRESH_TOKENS, REFRESH_TOKENS.USER_ID.eq(user)).getValues(REFRESH_TOKENS.ID))
			.containsExactlyInAnyOrder(liveOld, liveNew, recent);
		assertThat(db.fetch(STAFF_SESSIONS, STAFF_SESSIONS.STAFF_ID.eq(staff)).getValues(STAFF_SESSIONS.ID))
			.containsExactly(recentSession)
			.doesNotContain(oldSession);
	}

	private UUID token(UUID user, UUID family, Instant expiresAt) {
		UUID id = UUID.randomUUID();
		refreshTokens.insert(id, user, family, UUID.randomUUID().toString(), "test-device-0001", expiresAt,
				expiresAt.minus(Duration.ofDays(30)));
		return id;
	}

	private UUID session(UUID staff, Instant expiresAt) {
		UUID id = UUID.randomUUID();
		db.execute("INSERT INTO identity.staff_sessions (id, staff_id, created_at, expires_at) "
				+ "VALUES (?, ?, ?::timestamptz, ?::timestamptz)", id, staff, expiresAt.minus(Duration.ofHours(8)).toString(),
				expiresAt.toString());
		return id;
	}

}
