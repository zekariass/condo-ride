package com.condoride.api.safety.application;

import java.time.Clock;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.UUID;

import com.condoride.api.booking.application.FollowedTrips;
import com.condoride.api.booking.application.FollowedTrips.Trip;
import com.condoride.api.platform.crypto.OpaqueTokens;
import com.condoride.api.platform.id.Ids;
import com.condoride.api.platform.web.problem.ApiException;
import com.condoride.api.platform.web.problem.ErrorCode;
import com.condoride.api.safety.application.TripShareViews.NewShareLink;
import com.condoride.api.safety.application.TripShareViews.TripSharing;
import com.condoride.api.safety.infrastructure.ShareLinkStore;
import com.condoride.jooq.safety.tables.records.IncidentsRecord;
import com.condoride.jooq.safety.tables.records.TripShareLinksRecord;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

/** Making and ending links to follow a trip (technical design §15.1). What they show is {@link SharedTrips}. */
@Service
public class ShareLinks {

	private final ShareLinkStore links;

	private final FollowedTrips trips;

	private final SafetyProperties properties;

	private final Clock clock;

	ShareLinks(ShareLinkStore links, FollowedTrips trips, SafetyProperties properties, Clock clock) {
		this.links = links;
		this.trips = trips;
		this.properties = properties;
		this.clock = clock;
	}

	/** {@code NOT_FOUND} for somebody else's booking; {@code INVALID_STATE} unless it is confirmed or on board. */
	@Transactional
	public NewShareLink create(UUID passengerId, UUID bookingId) {
		Trip trip = own(passengerId, bookingId);
		if (!trip.underWay()) {
			throw new ApiException(ErrorCode.INVALID_STATE, "problem.share.notUnderWay");
		}
		links.lockBooking(bookingId);
		Instant now = now();
		if (links.countActive(bookingId, now) >= properties.linksPerTrip()) {
			throw new ApiException(ErrorCode.INVALID_STATE, "problem.share.tooMany", properties.linksPerTrip());
		}
		return insert(trip.rideId(), bookingId, null, passengerId, trip.dropoffAt(), now);
	}

	public TripSharing sharing(UUID passengerId, UUID bookingId) {
		own(passengerId, bookingId);
		return new TripSharing(links.countActive(bookingId, now()));
	}

	/** Every link of the booking stops working. Repeating it changes nothing. */
	@Transactional
	public void stop(UUID passengerId, UUID bookingId) {
		own(passengerId, bookingId);
		links.revoke(bookingId, now());
	}

	/** For one SMS to a trusted contact. Works until staff closes the call for help. */
	@Transactional(propagation = Propagation.MANDATORY)
	String forHelp(IncidentsRecord incident) {
		return insert(incident.getRideId(), incident.getBookingId(), incident.getId(), incident.getReporterUserId(),
				incident.getCreatedAt(), now()).url();
	}

	@Transactional(propagation = Propagation.MANDATORY)
	void endOf(UUID incidentId) {
		links.revokeOfIncident(incidentId, now());
	}

	private NewShareLink insert(UUID rideId, UUID bookingId, UUID incidentId, UUID userId, Instant plannedEnd,
			Instant now) {
		String token = OpaqueTokens.create();
		UUID id = Ids.newId();
		Instant from = plannedEnd.isAfter(now) ? plannedEnd : now;
		Instant expiresAt = from.plus(properties.linkGrace()).truncatedTo(ChronoUnit.MICROS);
		links.insert(new TripShareLinksRecord().setId(id)
			.setTokenHash(OpaqueTokens.sha256(token))
			.setRideId(rideId)
			.setBookingId(bookingId)
			.setIncidentId(incidentId)
			.setCreatedBy(userId)
			.setCreatedAt(now)
			.setExpiresAt(expiresAt));
		return new NewShareLink(id, properties.link(token), expiresAt);
	}

	private Trip own(UUID passengerId, UUID bookingId) {
		return trips.find(bookingId)
			.filter(trip -> trip.passengerId().equals(passengerId))
			.orElseThrow(() -> new ApiException(ErrorCode.NOT_FOUND));
	}

	private Instant now() {
		return clock.instant().truncatedTo(ChronoUnit.MICROS);
	}

}
