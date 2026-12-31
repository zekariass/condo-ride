package com.condoride.api.safety.application;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

import com.condoride.api.IntegrationTest;
import com.condoride.api.admin.application.AppConfigService;
import com.condoride.api.fleet.application.Vehicles;
import com.condoride.api.identity.application.AccountDirectory;
import com.condoride.api.notification.application.SmsSender;
import com.condoride.api.passenger.application.TrustedContacts;
import com.condoride.api.platform.metrics.Tally;
import com.condoride.api.platform.security.AccessTokens;
import com.condoride.api.ride.application.PublishedRides;
import com.condoride.api.ride.application.PublishedRides.Published;
import com.condoride.api.ride.application.Rides;
import com.condoride.api.safety.application.SosTypes.NewSos;
import com.condoride.api.safety.application.SosTypes.Sos;
import com.condoride.api.safety.application.SosTypes.TextStatus;
import com.condoride.api.safety.infrastructure.IncidentStore;
import com.condoride.api.safety.infrastructure.ShareLinkStore;
import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import org.jooq.DSLContext;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.MessageSource;
import org.springframework.core.task.SimpleAsyncTaskExecutor;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.transaction.support.TransactionTemplate;

import static org.assertj.core.api.Assertions.assertThat;

/** Texts of calls for help when the SMS provider fails, with a clock and a provider that the test controls. */
@IntegrationTest
class HelpTextsTests {

	@Autowired
	MockMvc mvc;

	@Autowired
	DSLContext db;

	@Autowired
	AccessTokens tokens;

	@Autowired
	IncidentStore incidents;

	@Autowired
	ShareLinkStore linkStore;

	@Autowired
	ShareLinks links;

	@Autowired
	Rides rides;

	@Autowired
	Vehicles vehicles;

	@Autowired
	AccountDirectory accounts;

	@Autowired
	MessageSource messages;

	@Autowired
	AppConfigService appConfig;

	@Autowired
	SafetyProperties properties;

	@Autowired
	TransactionTemplate tx;

	@Autowired
	TrustedContacts contacts;

	@Autowired
	CallsForHelp calls;

	private final TestClock clock = new TestClock();

	private final Provider provider = new Provider();

	private HelpTexts texts;

	private UUID driver;

	private Sos sos;

	@BeforeEach
	void setUp() throws Exception {
		db.execute("DELETE FROM safety.incident_texts");
		texts = new HelpTexts(incidents, links, rides, vehicles, accounts, provider, messages, appConfig, properties,
				new SimpleAsyncTaskExecutor(), tx, clock, new Tally(new SimpleMeterRegistry()));
		Published ride = new PublishedRides(mvc, db, tokens).publish(Instant.now().plus(Duration.ofHours(1)), 2);
		driver = ride.driverId();
		db.execute("UPDATE identity.users SET first_name = 'Abel', last_name = 'Tesfaye', preferred_language = 'am' "
				+ "WHERE id = ?", driver);
		contacts.add(driver, "Sara", "0711000009");
		sos = calls.call(driver, new NewSos(ride.id(), null));
		clock.now = Instant.now().truncatedTo(ChronoUnit.MICROS).plusSeconds(1);
		// Only the contact matters here.
		db.execute("DELETE FROM safety.incident_texts WHERE type = 'DESK_SOS'");
	}

	@Test
	void triesAgainAfterEveryPauseWithANewLink() {
		provider.failure = new SmsSender.SmsNotSentException("PROVIDER_DOWN", true);
		texts.run();
		assertThat(provider.sent).hasSize(1);
		texts.run();
		assertThat(provider.sent).as("waits for the pause").hasSize(1);
		clock.passes(Duration.ofSeconds(10));
		provider.failure = null;
		texts.run();
		assertThat(provider.sent).hasSize(2).allSatisfy(text -> assertThat(text).contains("Abel Tesfaye", "/t/", "991"))
			.doesNotHaveDuplicates();
		assertThat(status()).isEqualTo(TextStatus.SENT);
		clock.passes(Duration.ofHours(1));
		texts.run();
		assertThat(provider.sent).hasSize(2);
	}

	@Test
	void givesUpAfterFiveAttemptsOrAtOnceWhenItIsPointless() {
		provider.failure = new SmsSender.SmsNotSentException("PROVIDER_DOWN", true);
		for (int i = 0; i < 8; i++) {
			texts.run();
			clock.passes(Duration.ofMinutes(5));
		}
		assertThat(provider.sent).hasSize(5);
		assertThat(status()).isEqualTo(TextStatus.FAILED);

		db.execute("UPDATE safety.incident_texts SET status = 'PENDING', attempts = 0, next_attempt_at = now()");
		provider.failure = new SmsSender.SmsNotSentException("NOT_CONFIGURED", false);
		texts.run();
		assertThat(provider.sent).hasSize(6);
		assertThat(status()).isEqualTo(TextStatus.FAILED);
	}

	/** The instance died after the claim: another one takes over when the lease has ended. */
	@Test
	void anotherInstanceTakesOverAfterTheLease() {
		tx.executeWithoutResult(status -> incidents.claimText(clock.now, clock.now.plus(properties.lease())));
		texts.run();
		assertThat(provider.sent).isEmpty();
		clock.passes(properties.lease());
		texts.run();
		assertThat(provider.sent).hasSize(1);
	}

	@Test
	void nobodyIsAlarmedWhenTheySaidBeforeThatTheyAreSafe() {
		calls.safe(driver, sos.id());
		texts.run();
		assertThat(provider.sent).isEmpty();
	}

	@Test
	void phoneNumbersAndOldLinksAreDeleted() {
		texts.run();
		assertThat(links()).isEqualTo(1);
		clock.passes(Duration.ofDays(31));
		purge();
		assertThat(links()).isZero();
		assertThat(incidents.texts(sos.id())).hasSize(1);
		clock.passes(Duration.ofDays(60));
		purge();
		assertThat(incidents.texts(sos.id())).isEmpty();
		assertThat(incidents.find(sos.id())).isPresent();
	}

	private void purge() {
		new SafetyPurgeJob(linkStore, incidents, properties, clock).execute(null);
	}

	private int links() {
		return db.resultQuery("SELECT count(*)::int FROM safety.trip_share_links WHERE incident_id = ?", sos.id())
			.fetchOne(0, Integer.class);
	}

	private TextStatus status() {
		return calls.open(driver, sos.rideId()).contacts().getFirst().status();
	}

	private static final class Provider implements SmsSender {

		private final List<String> sent = new ArrayList<>();

		private SmsNotSentException failure;

		@Override
		public void sendOtp(String phoneE164, String code, Duration validFor, String language) {
			throw new UnsupportedOperationException();
		}

		@Override
		public String sendText(String phoneE164, String text) {
			assertThat(phoneE164).isEqualTo("+251711000009");
			sent.add(text);
			if (failure != null) {
				throw failure;
			}
			return null;
		}

	}

	private static final class TestClock extends Clock {

		/** As precise as the database; on Linux the system clock is more precise. */
		private Instant now = Instant.now().truncatedTo(ChronoUnit.MICROS);

		void passes(Duration duration) {
			now = now.plus(duration);
		}

		@Override
		public ZoneId getZone() {
			return ZoneOffset.UTC;
		}

		@Override
		public Clock withZone(ZoneId zone) {
			return this;
		}

		@Override
		public Instant instant() {
			return now;
		}

	}

}
