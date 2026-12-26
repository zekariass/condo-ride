package com.condoride.api.safety.application;

import java.time.Clock;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.UUID;

import com.condoride.api.booking.application.FollowedTrips;
import com.condoride.api.booking.application.FollowedTrips.Trip;
import com.condoride.api.notification.application.Recipients;
import com.condoride.api.notification.application.Recipients.Recipient;
import com.condoride.api.passenger.application.TrustedContact;
import com.condoride.api.passenger.application.TrustedContacts;
import com.condoride.api.platform.id.Ids;
import com.condoride.api.platform.ratelimit.RateLimiter;
import com.condoride.api.platform.web.problem.ApiException;
import com.condoride.api.platform.web.problem.ErrorCode;
import com.condoride.api.ride.application.Rides;
import com.condoride.api.ride.application.Rides.Ride;
import com.condoride.api.safety.application.SosTypes.NewSos;
import com.condoride.api.safety.application.SosTypes.PhonePosition;
import com.condoride.api.safety.application.SosTypes.Sos;
import com.condoride.api.safety.application.SosTypes.Status;
import com.condoride.api.safety.application.SosTypes.TextStatus;
import com.condoride.api.safety.application.SosTypes.ToldContact;
import com.condoride.api.safety.infrastructure.IncidentStore;
import com.condoride.jooq.safety.tables.records.IncidentTextsRecord;
import com.condoride.jooq.safety.tables.records.IncidentsRecord;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Somebody on a ride needs help (product requirements §20, technical design §15.1). The safety desk sees it in the
 * console, and the people the user chose get an SMS with a link to follow them.
 *
 * <p>Nothing here refuses a call from the driver or a passenger of the ride: not too many requests, not a ride that has
 * ended, not a missing position. Calling again on the same ride is the same call, so the phone may repeat it freely.
 */
@Service
public class CallsForHelp {

	static final String CONTACT_SOS = "CONTACT_SOS";

	static final String CONTACT_SAFE = "CONTACT_SAFE";

	static final String DESK_SOS = "DESK_SOS";

	private static final Logger log = LoggerFactory.getLogger(CallsForHelp.class);

	private static final String USER = "USER";

	/** Staff reads English; the desk's texts too. */
	private static final String DESK_LANGUAGE = "en";

	private final IncidentStore incidents;

	private final Rides rides;

	private final FollowedTrips trips;

	private final TrustedContacts contacts;

	private final Recipients recipients;

	private final HelpTexts texts;

	private final RateLimiter limiter;

	private final SafetyProperties properties;

	private final Clock clock;

	CallsForHelp(IncidentStore incidents, Rides rides, FollowedTrips trips, TrustedContacts contacts,
			Recipients recipients, HelpTexts texts, RateLimiter limiter, SafetyProperties properties, Clock clock) {
		this.incidents = incidents;
		this.rides = rides;
		this.trips = trips;
		this.contacts = contacts;
		this.recipients = recipients;
		this.texts = texts;
		this.limiter = limiter;
		this.properties = properties;
		this.clock = clock;
	}

	/** {@code NOT_FOUND} for somebody who is neither the driver nor was ever booked on the ride. */
	@Transactional
	public Sos call(UUID userId, NewSos request) {
		Ride ride = rides.find(request.rideId()).orElseThrow(() -> new ApiException(ErrorCode.NOT_FOUND));
		boolean driver = ride.driverId().equals(userId);
		Trip trip = driver ? null
				: trips.latest(userId, ride.id()).orElseThrow(() -> new ApiException(ErrorCode.NOT_FOUND));
		incidents.lockReporter(userId);
		Instant now = now();
		IncidentsRecord open = incidents.openSos(userId, ride.id()).orElse(null);
		UUID id;
		if (open == null) {
			id = Ids.newId();
			incidents.insert(new IncidentsRecord().setId(id)
				.setKind("SOS")
				.setReporterUserId(userId)
				.setReporterRole(driver ? "DRIVER" : "PASSENGER")
				.setRideId(ride.id())
				.setBookingId(driver ? null : trip.bookingId())
				.setStatus(Status.OPEN.name())
				.setCreatedAt(now));
			incidents.insertEntry(id, "RAISED", USER, userId, null, now);
			tell(id, userId, CONTACT_SOS, now);
			tellDesk(id, now);
			alarm(id, ride.id());
		}
		else {
			id = open.getId();
			if (open.getSafeAt() != null) {
				incidents.reopen(id);
				incidents.insertEntry(id, "CALLED_AGAIN", USER, userId, null, now);
				incidents.dropPendingTexts(id, CONTACT_SAFE);
				tell(id, userId, CONTACT_SOS, now);
				tellDesk(id, now);
				alarm(id, ride.id());
			}
		}
		if (request.location() != null) {
			locate(id, request.location(), now);
		}
		return view(incidents.find(id).orElseThrow());
	}

	/** The one that is not closed yet, or {@code null}. */
	public Sos open(UUID userId, UUID rideId) {
		return incidents.openSos(userId, rideId).map(this::view).orElse(null);
	}

	/** Changes nothing once it is closed; the answer says so. */
	@Transactional
	public Sos moved(UUID userId, UUID id, PhonePosition position) {
		own(userId, id);
		limiter.hit("sos-location:" + userId, properties.locationsPerUser());
		locate(id, position, now());
		return view(incidents.find(id).orElseThrow());
	}

	/** Those who were told hear it too. The safety desk still makes sure, and closes it. */
	@Transactional
	public Sos safe(UUID userId, UUID id) {
		own(userId, id);
		IncidentsRecord incident = incidents.lock(id).orElseThrow();
		if (incident.getSafeAt() == null && !Status.CLOSED.name().equals(incident.getStatus())) {
			Instant now = now();
			incidents.safe(id, now);
			incidents.insertEntry(id, "SAFE", USER, userId, null, now);
			// One that nobody has read yet is not sent first and taken back a moment later.
			incidents.dropPendingTexts(id, CONTACT_SOS);
			tellSafe(id, now);
		}
		return view(incidents.find(id).orElseThrow());
	}

	// ------------------------------------------------------------------------------------------------ texts

	private void tell(UUID id, UUID userId, String type, Instant now) {
		String language = recipients.find(userId).map(Recipient::language).orElse("am");
		for (TrustedContact contact : contacts.of(userId)) {
			queue(id, type, contact.name(), contact.phone(), language, now);
		}
		texts.sendAfterCommit();
	}

	/** Only to those whose first SMS went out, or may have. */
	private void tellSafe(UUID id, Instant now) {
		for (IncidentTextsRecord told : incidents.texts(id)) {
			if (CONTACT_SOS.equals(told.getType()) && told.getAttempts() > 0) {
				queue(id, CONTACT_SAFE, told.getContactName(), told.getPhoneE164(), told.getLanguage(), now);
			}
		}
		texts.sendAfterCommit();
	}

	private void tellDesk(UUID id, Instant now) {
		properties.deskPhones().forEach(phone -> queue(id, DESK_SOS, null, phone, DESK_LANGUAGE, now));
	}

	private void queue(UUID id, String type, String name, String phone, String language, Instant now) {
		incidents.queueText(new IncidentTextsRecord().setId(Ids.newId())
			.setIncidentId(id)
			.setType(type)
			.setContactName(name)
			.setPhoneE164(phone)
			.setLanguage(language)
			.setNextAttemptAt(now)
			.setCreatedAt(now));
	}

	/** Monitoring pages the safety desk on this line (technical design §24). */
	private static void alarm(UUID id, UUID rideId) {
		log.error("SOS: call for help {} on ride {}", id, rideId);
	}

	// ------------------------------------------------------------------------------------------------ helpers

	private void locate(UUID id, PhonePosition position, Instant now) {
		incidents.locate(id, position.point().toPoint(), position.accuracyM(), now);
	}

	private void own(UUID userId, UUID id) {
		incidents.find(id)
			.filter(incident -> incident.getReporterUserId().equals(userId))
			.orElseThrow(() -> new ApiException(ErrorCode.NOT_FOUND));
	}

	private Sos view(IncidentsRecord incident) {
		List<ToldContact> told = incidents.texts(incident.getId())
			.stream()
			.filter(text -> CONTACT_SOS.equals(text.getType()))
			.map(text -> new ToldContact(text.getContactName(), TextStatus.valueOf(text.getStatus())))
			.toList();
		return new Sos(incident.getId(), incident.getRideId(), incident.getCreatedAt(), incident.getTakenAt(),
				incident.getSafeAt(), Status.CLOSED.name().equals(incident.getStatus()), told);
	}

	private Instant now() {
		return clock.instant().truncatedTo(ChronoUnit.MICROS);
	}

}
