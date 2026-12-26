package com.condoride.api.safety.application;

import java.security.SecureRandom;
import java.time.Clock;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;

import com.condoride.api.booking.application.FollowedTrips;
import com.condoride.api.booking.application.FollowedTrips.Trip;
import com.condoride.api.geo.application.PlaceService;
import com.condoride.api.geo.application.PlaceView;
import com.condoride.api.platform.id.Ids;
import com.condoride.api.platform.ratelimit.RateLimiter;
import com.condoride.api.platform.web.problem.ApiException;
import com.condoride.api.platform.web.problem.ErrorCode;
import com.condoride.api.platform.web.problem.FieldErrors;
import com.condoride.api.ride.application.Rides;
import com.condoride.api.ride.application.Rides.Ride;
import com.condoride.api.safety.application.DeskViews.Role;
import com.condoride.api.safety.application.SupportTypes.CaseTrip;
import com.condoride.api.safety.application.SupportTypes.CaseView;
import com.condoride.api.safety.application.SupportTypes.Conversation;
import com.condoride.api.safety.application.SupportTypes.Message;
import com.condoride.api.safety.application.SupportTypes.NewCase;
import com.condoride.api.safety.application.SupportTypes.Status;
import com.condoride.api.safety.application.SupportTypes.Topic;
import com.condoride.api.safety.infrastructure.SupportStore;
import com.condoride.jooq.safety.tables.records.SupportCasesRecord;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Users ask for help or report something, and talk about it with staff (technical design §15.2). They see what was said
 * and nothing else: no names of staff, no notes. Whoever they report never learns of it here.
 */
@Service
public class SupportCases {

	static final String MESSAGE = "MESSAGE";

	private static final String USER = "USER";

	/** Without signs that are mistaken for others when read out. */
	private static final String CODE_ALPHABET = "23456789ABCDEFGHJKMNPQRSTUVWXYZ";

	private static final int CODE_ATTEMPTS = 10;

	private static final SecureRandom RANDOM = new SecureRandom();

	private final SupportStore cases;

	private final FollowedTrips trips;

	private final Rides rides;

	private final PlaceService places;

	private final RateLimiter limiter;

	private final SupportProperties properties;

	private final Clock clock;

	SupportCases(SupportStore cases, FollowedTrips trips, Rides rides, PlaceService places, RateLimiter limiter,
			SupportProperties properties, Clock clock) {
		this.cases = cases;
		this.trips = trips;
		this.rides = rides;
		this.places = places;
		this.limiter = limiter;
		this.properties = properties;
		this.clock = clock;
	}

	/** {@code NOT_FOUND} for a trip that is not the user's; {@code INVALID_STATE} with too many open cases. */
	@Transactional
	public Conversation open(UUID userId, NewCase request) {
		UUID rideId = trip(userId, request);
		limiter.hit("support:" + userId, properties.messagesPerUser());
		cases.lockUser(userId);
		if (cases.countNotClosed(userId) >= properties.openCasesPerUser()) {
			throw new ApiException(ErrorCode.INVALID_STATE, "problem.support.tooMany", properties.openCasesPerUser());
		}
		Instant now = now();
		SupportCasesRecord row = new SupportCasesRecord().setId(Ids.newId())
			.setUserId(userId)
			.setUserRole(request.role().name())
			.setTopic(request.topic().name())
			.setRideId(rideId)
			.setBookingId(request.bookingId())
			.setStatus(Status.OPEN.name())
			.setWaitingSince(now)
			.setLastMessageAt(now)
			.setCreatedAt(now);
		insert(row);
		cases.insertEntry(row.getId(), MESSAGE, USER, userId, request.message().strip(), now);
		return conversation(row);
	}

	/** The latest first, 50 at most. */
	public List<CaseView> list(UUID userId) {
		return views(cases.ofUser(userId));
	}

	public Conversation get(UUID userId, UUID id) {
		return conversation(cases.find(id).filter(row -> row.getUserId().equals(userId)).orElseThrow(SupportCases::notFound));
	}

	/** Opens a closed case again, for a while; {@code INVALID_STATE} afterwards. */
	@Transactional
	public Conversation write(UUID userId, UUID id, String text) {
		SupportCasesRecord row = cases.lock(id)
			.filter(found -> found.getUserId().equals(userId))
			.orElseThrow(SupportCases::notFound);
		if (!canReply(row)) {
			throw new ApiException(ErrorCode.INVALID_STATE, "problem.support.closed");
		}
		limiter.hit("support:" + userId, properties.messagesPerUser());
		Instant now = now();
		cases.insertEntry(id, MESSAGE, USER, userId, text.strip(), now);
		if (!Status.OPEN.name().equals(row.getStatus())) {
			row.setStatus(Status.OPEN.name()).setWaitingSince(now).setOutcome(null).setClosedBy(null).setClosedAt(null);
		}
		// Somebody who writes again keeps their place: they wait since their first message.
		cases.update(row.setLastMessageAt(now));
		return conversation(row);
	}

	// ------------------------------------------------------------------------------------------------ helpers

	/** @return the ride it is about, or {@code null} */
	private UUID trip(UUID userId, NewCase request) {
		boolean driver = request.role() == Role.DRIVER;
		if (driver && request.bookingId() != null) {
			throw FieldErrors.of("bookingId", "only for a passenger");
		}
		if (!driver && request.rideId() != null) {
			throw FieldErrors.of("rideId", "only for a driver");
		}
		if (request.bookingId() != null) {
			return trips.find(request.bookingId())
				.filter(trip -> trip.passengerId().equals(userId))
				.orElseThrow(SupportCases::notFound)
				.rideId();
		}
		if (request.rideId() != null) {
			return rides.find(request.rideId())
				.filter(ride -> ride.driverId().equals(userId))
				.orElseThrow(SupportCases::notFound)
				.id();
		}
		return null;
	}

	private void insert(SupportCasesRecord row) {
		for (int attempt = 0; attempt < CODE_ATTEMPTS; attempt++) {
			if (cases.insert(row.setCode(newCode()))) {
				return;
			}
		}
		throw new IllegalStateException("no free case code found");
	}

	private static String newCode() {
		StringBuilder code = new StringBuilder("SC-");
		for (int i = 0; i < 5; i++) {
			code.append(CODE_ALPHABET.charAt(RANDOM.nextInt(CODE_ALPHABET.length())));
		}
		return code.toString();
	}

	private boolean canReply(SupportCasesRecord row) {
		return row.getClosedAt() == null || clock.instant().isBefore(row.getClosedAt().plus(properties.reopenWithin()));
	}

	private Conversation conversation(SupportCasesRecord row) {
		List<Message> messages = cases.entries(row.getId())
			.stream()
			.filter(entry -> MESSAGE.equals(entry.getType()))
			.map(entry -> new Message(entry.getId(), USER.equals(entry.getActorType()), entry.getText(), entry.getAt()))
			.toList();
		return new Conversation(views(List.of(row)).getFirst(), messages);
	}

	/** Same order. */
	private List<CaseView> views(List<SupportCasesRecord> rows) {
		Map<UUID, Found> found = rows.stream()
			.filter(row -> row.getRideId() != null)
			.collect(Collectors.toMap(SupportCasesRecord::getId, this::found));
		Map<UUID, PlaceView> byPlace = places.findAll(
				found.values().stream().flatMap(trip -> Set.of(trip.from(), trip.to()).stream()).collect(Collectors.toSet()));
		return rows.stream()
			.map(row -> new CaseView(row.getId(), row.getCode(), Topic.valueOf(row.getTopic()),
					Status.valueOf(row.getStatus()), view(row, found.get(row.getId()), byPlace), row.getCreatedAt(),
					row.getLastMessageAt(), canReply(row)))
			.toList();
	}

	private Found found(SupportCasesRecord row) {
		if (row.getBookingId() != null) {
			Trip trip = trips.find(row.getBookingId()).orElseThrow();
			return new Found(trip.code(), trip.pickupPlaceId(), trip.dropoffPlaceId(), trip.pickupAt());
		}
		Ride ride = rides.find(row.getRideId()).orElseThrow();
		return new Found(null, ride.stops().getFirst().placeId(), ride.stops().getLast().placeId(), ride.departureAt());
	}

	private static CaseTrip view(SupportCasesRecord row, Found trip, Map<UUID, PlaceView> places) {
		if (trip == null) {
			return null;
		}
		PlaceView from = places.get(trip.from());
		PlaceView to = places.get(trip.to());
		return new CaseTrip(row.getBookingId(), row.getRideId(), trip.code(), from.nameEn(), from.nameAm(), to.nameEn(),
				to.nameAm(), trip.at());
	}

	private static ApiException notFound() {
		return new ApiException(ErrorCode.NOT_FOUND);
	}

	private Instant now() {
		return clock.instant().truncatedTo(ChronoUnit.MICROS);
	}

	private record Found(String code, UUID from, UUID to, Instant at) {
	}

}
