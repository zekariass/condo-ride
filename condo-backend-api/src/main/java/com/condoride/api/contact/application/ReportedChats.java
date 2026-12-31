package com.condoride.api.contact.application;

import java.util.Collection;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;

import com.condoride.api.booking.application.FollowedTrips;
import com.condoride.api.contact.application.ContactTypes.ReportedChat;
import com.condoride.api.contact.application.ContactTypes.ReportedMessage;
import com.condoride.api.contact.application.ContactTypes.Role;
import com.condoride.api.contact.infrastructure.ChatStore;
import com.condoride.api.identity.application.AccountDirectory;
import com.condoride.api.identity.application.AccountDirectory.Contact;
import com.condoride.jooq.contact.tables.records.MessagesRecord;

import org.springframework.stereotype.Service;

/**
 * What was written on a trip, for the safety desk. Whoever calls this makes sure that there is a report or a call for
 * help about the trip, and records the reading in the audit log: that is what the privacy policy promises.
 */
@Service
public class ReportedChats {

	private final ChatStore chats;

	private final FollowedTrips trips;

	private final AccountDirectory accounts;

	ReportedChats(ChatStore chats, FollowedTrips trips, AccountDirectory accounts) {
		this.chats = chats;
		this.trips = trips;
		this.accounts = accounts;
	}

	/** Of one passenger. Empty when nothing was written, or it is gone already. */
	public List<ReportedChat> ofBooking(UUID bookingId) {
		return read(Set.of(bookingId));
	}

	/** Of all passengers, when the driver reported something. */
	public List<ReportedChat> ofRide(UUID rideId) {
		return read(chats.bookingsOn(rideId));
	}

	private List<ReportedChat> read(Collection<UUID> bookingIds) {
		Map<UUID, List<MessagesRecord>> messages = chats.of(bookingIds);
		Set<UUID> people = new HashSet<>();
		messages.values().forEach(said -> people.addAll(List.of(said.getFirst().getPassengerId(), said.getFirst().getDriverId())));
		Map<UUID, Contact> names = accounts.contacts(people);
		return messages.entrySet().stream().map(chat -> {
			MessagesRecord first = chat.getValue().getFirst();
			return new ReportedChat(chat.getKey(), trips.find(chat.getKey()).orElseThrow().code(),
					name(names.get(first.getPassengerId())), name(names.get(first.getDriverId())),
					chat.getValue()
						.stream()
						.map(message -> new ReportedMessage(message.getId(), message.getByDriver() ? Role.DRIVER : Role.PASSENGER,
								message.getText(), message.getSentAt()))
						.toList());
		}).toList();
	}

	private static String name(Contact person) {
		return person == null ? "" : Objects.requireNonNullElse(person.firstName(), "");
	}

}
