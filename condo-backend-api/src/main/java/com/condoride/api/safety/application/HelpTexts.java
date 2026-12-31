package com.condoride.api.safety.application;

import java.time.Clock;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.Locale;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.stream.Collectors;
import java.util.stream.Stream;

import com.condoride.api.admin.application.AppConfigProperties.EmergencyNumber;
import com.condoride.api.admin.application.AppConfigService;
import com.condoride.api.fleet.application.Vehicles;
import com.condoride.api.fleet.application.Vehicles.VehicleView;
import com.condoride.api.identity.application.AccountDirectory;
import com.condoride.api.notification.application.SmsSender;
import com.condoride.api.notification.application.SmsSender.SmsNotSentException;
import com.condoride.api.platform.metrics.Tally;
import com.condoride.api.ride.application.Rides;
import com.condoride.api.safety.infrastructure.IncidentStore;
import com.condoride.jooq.safety.tables.records.IncidentTextsRecord;
import com.condoride.jooq.safety.tables.records.IncidentsRecord;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.context.MessageSource;
import org.springframework.core.task.TaskExecutor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * Sends the SMS of calls for help: right after the call, and every few seconds until each has gone out or was given up.
 * They do not wait for quiet hours, and no limit on messages counts them. Several instances can work at once, because a
 * claimed text is out of reach for the others until its lease ends; one that dies after sending sends it again.
 *
 * <p>Logs carry ids and error codes only.
 */
@Service
public class HelpTexts {

	private static final Logger log = LoggerFactory.getLogger(HelpTexts.class);

	private final IncidentStore incidents;

	private final ShareLinks links;

	private final Rides rides;

	private final Vehicles vehicles;

	private final AccountDirectory accounts;

	private final SmsSender sms;

	private final MessageSource messages;

	private final AppConfigService appConfig;

	private final SafetyProperties properties;

	private final TaskExecutor executor;

	private final TransactionTemplate tx;

	private final Clock clock;

	private final Tally tally;

	private final AtomicInteger waiting = new AtomicInteger();

	HelpTexts(IncidentStore incidents, ShareLinks links, Rides rides, Vehicles vehicles, AccountDirectory accounts,
			SmsSender sms, MessageSource messages, AppConfigService appConfig, SafetyProperties properties,
			@Qualifier("applicationTaskExecutor") TaskExecutor executor, TransactionTemplate tx, Clock clock,
			Tally tally) {
		this.incidents = incidents;
		this.links = links;
		this.rides = rides;
		this.vehicles = vehicles;
		this.accounts = accounts;
		this.sms = sms;
		this.messages = messages;
		this.appConfig = appConfig;
		this.properties = properties;
		this.executor = executor;
		this.tx = tx;
		this.clock = clock;
		this.tally = tally;
		tally.startAtZero(SmsSender.TALLY, "kind", "help", "outcome", "accepted");
		tally.startAtZero(SmsSender.TALLY, "kind", "help", "outcome", "failed");
	}

	void sendAfterCommit() {
		if (!properties.deliverAtOnce()) {
			return;
		}
		TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
			@Override
			public void afterCommit() {
				wake();
			}
		});
	}

	private void wake() {
		if (waiting.getAndIncrement() > 0) {
			return;
		}
		try {
			executor.execute(this::rounds);
		}
		catch (RuntimeException ex) {
			waiting.set(0);
			log.warn("Texts of a call for help wait for the job ({})", ex.getClass().getSimpleName());
		}
	}

	private void rounds() {
		int seen;
		do {
			seen = waiting.get();
			try {
				run();
			}
			catch (RuntimeException ex) {
				log.error("Could not send texts of a call for help; the job tries again", ex);
			}
		}
		while (waiting.addAndGet(-seen) > 0);
	}

	/** Everything that is due, one by one. */
	public void run() {
		Outgoing next;
		do {
			next = tx.execute(status -> claim());
			if (next != null && next.text() != null) {
				send(next);
			}
		}
		while (next != null);
	}

	/** @return {@code null} when nothing is due */
	private Outgoing claim() {
		Instant now = now();
		IncidentTextsRecord claimed = incidents.claimText(now, now.plus(properties.lease())).orElse(null);
		if (claimed == null) {
			return null;
		}
		IncidentsRecord incident = incidents.find(claimed.getIncidentId()).orElseThrow();
		if (claimed.getAttempts() > properties.maxAttempts()) {
			incidents.textFailed(claimed, "OUTCOME_UNKNOWN");
			return new Outgoing(claimed, null);
		}
		if (incident.getClosedAt() != null && !CallsForHelp.CONTACT_SAFE.equals(claimed.getType())) {
			incidents.textFailed(claimed, "OUTDATED");
			return new Outgoing(claimed, null);
		}
		return new Outgoing(claimed, text(claimed, incident));
	}

	private void send(Outgoing outgoing) {
		IncidentTextsRecord claimed = outgoing.claimed();
		try {
			sms.sendText(claimed.getPhoneE164(), outgoing.text());
			countSms(true);
			incidents.textSent(claimed, now());
		}
		catch (SmsNotSentException ex) {
			failed(claimed, ex.errorCode(), ex.worthRetrying());
		}
		catch (RuntimeException ex) {
			failed(claimed, "UNEXPECTED", true);
		}
	}

	private void countSms(boolean accepted) {
		tally.count(SmsSender.TALLY, "kind", "help", "outcome", accepted ? "accepted" : "failed");
	}

	private void failed(IncidentTextsRecord claimed, String errorCode, boolean worthRetrying) {
		countSms(false);
		int attempts = claimed.getAttempts();
		if (worthRetrying && attempts < properties.maxAttempts()) {
			incidents.retryText(claimed, errorCode, now().plus(properties.retryAfter().get(attempts - 1)));
			return;
		}
		incidents.textFailed(claimed, errorCode);
		log.error("Text {} of call for help {} given up: {}", claimed.getType(), claimed.getIncidentId(), errorCode);
	}

	private String text(IncidentTextsRecord claimed, IncidentsRecord incident) {
		Locale locale = Locale.forLanguageTag(claimed.getLanguage());
		UUID userId = incident.getReporterUserId();
		String name = accounts.reachable(Set.of(userId)).get(userId).fullName();
		String somebody = name.isBlank() ? messages.getMessage("sms.sos.nameless", null, locale) : name;
		if (CallsForHelp.CONTACT_SAFE.equals(claimed.getType())) {
			return messages.getMessage("sms.sos.safe", new Object[] { somebody }, locale);
		}
		String vehicle = vehicle(incident.getRideId(), claimed.getLanguage());
		if (CallsForHelp.DESK_SOS.equals(claimed.getType())) {
			String role = messages.getMessage("sms.sos.role." + incident.getReporterRole(), null, locale);
			return messages.getMessage("sms.sos.desk", new Object[] { somebody, role, vehicle }, locale);
		}
		return messages.getMessage("sms.sos.contact",
				new Object[] { somebody, vehicle, links.forHelp(incident), police() }, locale);
	}

	private String police() {
		return appConfig.current()
			.emergencyNumbers()
			.stream()
			.filter(line -> line.key().equals("police"))
			.map(EmergencyNumber::number)
			.findFirst()
			.orElseThrow();
	}

	/** {@code white Toyota Corolla, 2 AA B12345}: what somebody outside can recognise. */
	private String vehicle(UUID rideId, String language) {
		VehicleView vehicle = vehicles.find(rides.find(rideId).orElseThrow().vehicleId()).orElseThrow();
		String colour = language.equals("am") ? vehicle.colourAm() : vehicle.colourEn();
		String car = Stream.of(colour, vehicle.make(), vehicle.model())
			.filter(Objects::nonNull)
			.collect(Collectors.joining(" "));
		String plate = vehicle.plateCode() + " " + vehicle.plateRegion() + " " + vehicle.plateNumber();
		return car.isEmpty() ? plate : car + ", " + plate;
	}

	private Instant now() {
		return clock.instant().truncatedTo(ChronoUnit.MICROS);
	}

	/** @param text {@code null} when it was given up instead */
	private record Outgoing(IncidentTextsRecord claimed, String text) {

		/** Never print the link or the person. */
		@Override
		public String toString() {
			return "Outgoing[]";
		}

	}

}
