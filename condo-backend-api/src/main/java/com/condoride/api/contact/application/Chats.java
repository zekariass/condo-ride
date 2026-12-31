package com.condoride.api.contact.application;

import java.time.Clock;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;

import com.condoride.api.booking.application.BookingStatus;
import com.condoride.api.booking.application.FollowedTrips;
import com.condoride.api.contact.application.ContactTypes.Chat;
import com.condoride.api.contact.application.ContactTypes.Contact;
import com.condoride.api.contact.application.ContactTypes.Message;
import com.condoride.api.contact.application.ContactTypes.Role;
import com.condoride.api.contact.application.ContactTypes.Trip;
import com.condoride.api.contact.infrastructure.ChatStore;
import com.condoride.api.geo.application.PlaceService;
import com.condoride.api.geo.application.PlaceView;
import com.condoride.api.identity.application.AccountDirectory;
import com.condoride.api.identity.application.AccountDirectory.Reachable;
import com.condoride.api.notification.application.MessageInbox;
import com.condoride.api.notification.application.Notice;
import com.condoride.api.notification.application.Notice.Target;
import com.condoride.api.notification.application.Notice.TargetKind;
import com.condoride.api.notification.application.NoticeType;
import com.condoride.api.notification.application.Notifier;
import com.condoride.api.platform.ratelimit.RateLimiter;
import com.condoride.api.platform.web.problem.ApiException;
import com.condoride.api.platform.web.problem.ErrorCode;
import com.condoride.api.ride.application.Rides;
import com.condoride.api.ride.application.Rides.Ride;
import com.condoride.jooq.contact.tables.records.MessagesRecord;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Passenger and driver of a booking reach each other (technical design §15.3): in writing from the confirmation on, by
 * phone around the ride, and neither once it is over for a while. The app calls with the phone's own dialler, so both
 * get the real number, and only for that time (D-21).
 */
@Service
public class Chats {

	private final ChatStore chats;

	private final FollowedTrips trips;

	private final Rides rides;

	private final PlaceService places;

	private final AccountDirectory accounts;

	private final Notifier notifier;

	private final MessageInbox inbox;

	private final RateLimiter limiter;

	private final ContactProperties properties;

	private final Clock clock;

	Chats(ChatStore chats, FollowedTrips trips, Rides rides, PlaceService places, AccountDirectory accounts,
			Notifier notifier, MessageInbox inbox, RateLimiter limiter, ContactProperties properties, Clock clock) {
		this.chats = chats;
		this.trips = trips;
		this.rides = rides;
		this.places = places;
		this.accounts = accounts;
		this.notifier = notifier;
		this.inbox = inbox;
		this.limiter = limiter;
		this.properties = properties;
		this.clock = clock;
	}

	/** {@code NOT_FOUND} for everybody but the two, and for a booking that was never theirs to talk about. */
	public Contact contact(UUID userId, UUID bookingId) {
		Side side = side(userId, bookingId);
		return contacts(List.of(side)).getFirst();
	}

	/** Everybody with a seat on the driver's ride, in the order of getting on. */
	public List<Contact> passengers(UUID driverId, UUID rideId) {
		Ride ride = rides.find(rideId).filter(found -> found.driverId().equals(driverId)).orElseThrow(Chats::notFound);
		return contacts(trips.onRide(rideId).stream().map(trip -> new Side(trip, ride, true)).toList());
	}

	public Chat chat(UUID userId, UUID bookingId) {
		Side side = side(userId, bookingId);
		List<MessagesRecord> messages = chats.of(Set.of(bookingId)).getOrDefault(bookingId, List.of());
		Instant read = chats.readUntil(Set.of(bookingId), !side.driver()).get(bookingId);
		Map<UUID, PlaceView> byId = places(side);
		PlaceView from = byId.get(side.trip().pickupPlaceId());
		PlaceView to = byId.get(side.trip().dropoffPlaceId());
		return new Chat(contacts(List.of(side)).getFirst(),
				new Trip(from.nameEn(), from.nameAm(), to.nameEn(), to.nameAm(), side.trip().pickupAt()),
				messages.stream().map(message -> message(message, side.driver(), read)).toList());
	}

	/** {@code INVALID_STATE} before the booking is confirmed and once it is over. */
	@Transactional
	public Message write(UUID userId, UUID bookingId, String text) {
		limiter.hit("chat:" + userId, properties.messagesPerUser());
		Side side = side(userId, bookingId);
		Instant now = clock.instant().truncatedTo(ChronoUnit.MICROS);
		if (!open(side, now)) {
			throw new ApiException(ErrorCode.INVALID_STATE, "problem.chat.closed");
		}
		chats.lock(bookingId);
		boolean announce = worthTelling(side, now);
		MessagesRecord row = chats.insert(bookingId, side.ride().id(), side.trip().passengerId(), side.ride().driverId(),
				side.driver(), text.strip(), now);
		if (announce) {
			tell(side, row.getId());
		}
		return message(row, side.driver(), null);
	}

	@Transactional
	public void read(UUID userId, UUID bookingId, Instant until) {
		Side side = side(userId, bookingId);
		Instant now = clock.instant();
		chats.read(bookingId, side.driver(), until.isAfter(now) ? now : until);
		inbox.markReadAbout(userId, TargetKind.CHAT, bookingId);
	}

	// ------------------------------------------------------------------------------------------------ helpers

	/** @param driver whether the driver asks, not the passenger */
	private record Side(FollowedTrips.Trip trip, Ride ride, boolean driver) {
	}

	private Side side(UUID userId, UUID bookingId) {
		FollowedTrips.Trip trip = trips.find(bookingId).orElseThrow(Chats::notFound);
		Ride ride = rides.find(trip.rideId()).orElseThrow(Chats::notFound);
		boolean driver = ride.driverId().equals(userId);
		if (!driver && !trip.passengerId().equals(userId)) {
			throw notFound();
		}
		return switch (trip.status()) {
			case CONFIRMED, BOARDED, COMPLETED, NO_SHOW -> new Side(trip, ride, driver);
			// What was said before it was cancelled can still be read.
			case CANCELLED -> {
				if (chats.of(Set.of(bookingId)).isEmpty()) {
					throw notFound();
				}
				yield new Side(trip, ride, driver);
			}
			default -> throw notFound();
		};
	}

	/** @return when it ends for good, or {@code null} while the trip is ahead or under way */
	private Instant openUntil(FollowedTrips.Trip trip) {
		return trip.status() == BookingStatus.COMPLETED && trip.droppedOffAt() != null
				? trip.droppedOffAt().plus(properties.openAfter()) : null;
	}

	private boolean open(Side side, Instant now) {
		FollowedTrips.Trip trip = side.trip();
		if (trip.underWay()) {
			return now.isBefore(trip.dropoffAt().plus(properties.lostAfter()));
		}
		Instant until = openUntil(trip);
		return until != null && now.isBefore(until);
	}

	/** Same order. */
	private List<Contact> contacts(List<Side> sides) {
		Set<UUID> ids = sides.stream().map(side -> side.trip().bookingId()).collect(Collectors.toSet());
		Map<UUID, List<MessagesRecord>> messages = chats.of(ids);
		// All of one list are asked by the same side.
		boolean driver = !sides.isEmpty() && sides.getFirst().driver();
		Map<UUID, Instant> readByMe = chats.readUntil(ids, driver);
		Map<UUID, Instant> readByThem = chats.readUntil(ids, !driver);
		Map<UUID, Reachable> people = accounts.reachable(sides.stream().map(Chats::other).collect(Collectors.toSet()));
		Instant now = clock.instant();
		return sides.stream().map(side -> {
			UUID id = side.trip().bookingId();
			List<MessagesRecord> said = messages.getOrDefault(id, List.of());
			Reachable person = people.get(other(side));
			boolean open = open(side, now);
			Instant callFrom = side.ride().departureAt().minus(properties.callsBefore());
			return new Contact(id, side.ride().id(), side.driver() ? Role.PASSENGER : Role.DRIVER,
					person == null ? null : person.firstName(), open, open ? openUntil(side.trip()) : null, callFrom,
					open && person != null && !now.isBefore(callFrom) ? person.phoneE164() : null,
					(int) said.stream().filter(message -> unread(message, side.driver(), readByMe.get(id))).count(),
					said.isEmpty() ? null : message(said.getLast(), side.driver(), readByThem.get(id)));
		}).toList();
	}

	private static UUID other(Side side) {
		return side.driver() ? side.trip().passengerId() : side.ride().driverId();
	}

	/** Written by the other one after what this side has read. */
	private static boolean unread(MessagesRecord message, boolean driver, Instant readUntil) {
		return message.getByDriver() != driver && (readUntil == null || message.getSentAt().isAfter(readUntil));
	}

	private static Message message(MessagesRecord row, boolean driver, Instant readByOther) {
		boolean mine = row.getByDriver() == driver;
		return new Message(row.getId(), mine, row.getText(), row.getSentAt(),
				mine && readByOther != null && !row.getSentAt().isAfter(readByOther));
	}

	/** Not a push for every line of somebody who writes in short lines: the first one unread, and after a pause. */
	private boolean worthTelling(Side side, Instant now) {
		UUID id = side.trip().bookingId();
		Instant read = chats.readUntil(Set.of(id), !side.driver()).get(id);
		return chats.of(Set.of(id))
			.getOrDefault(id, List.of())
			.stream()
			.filter(message -> unread(message, !side.driver(), read))
			.allMatch(message -> message.getSentAt().isBefore(now.minus(properties.tellAgainAfter())));
	}

	/** Never what was written, nor by whom: it is shown on a locked phone. */
	private void tell(Side side, UUID messageId) {
		Map<UUID, PlaceView> byId = places(side);
		Map<String, Notice.Param> params = new HashMap<>();
		params.put("from", name(byId.get(side.trip().pickupPlaceId())));
		params.put("to", name(byId.get(side.trip().dropoffPlaceId())));
		params.put("at", new Notice.At(side.trip().pickupAt()));
		notifier.send(new Notice(side.driver() ? NoticeType.CHAT_FROM_DRIVER : NoticeType.CHAT_FROM_PASSENGER, other(side),
				params, new Target(TargetKind.CHAT, side.trip().bookingId(), Map.of()), "chat:" + messageId, null,
				side.trip().pickupAt()));
	}

	private Map<UUID, PlaceView> places(Side side) {
		return places.findAll(Set.of(side.trip().pickupPlaceId(), side.trip().dropoffPlaceId()));
	}

	private static Notice.Name name(PlaceView place) {
		return new Notice.Name(place.nameEn(), place.nameAm());
	}

	private static ApiException notFound() {
		return new ApiException(ErrorCode.NOT_FOUND);
	}

}
