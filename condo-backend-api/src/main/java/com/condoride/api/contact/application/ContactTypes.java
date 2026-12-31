package com.condoride.api.contact.application;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

/** Passenger and driver of a booking to each other (API specification §2.10), and what staff may read (§2.9.10). */
public final class ContactTypes {

	static final int MAX_TEXT = 500;

	private ContactTypes() {
	}

	@Schema(name = "ContactRole")
	public enum Role {
		PASSENGER, DRIVER
	}

	/**
	 * The other person of a booking.
	 *
	 * @param role of the other person
	 * @param firstName absent when the account has none any more
	 * @param canWrite now
	 * @param openUntil writing and calling end then; absent while the trip is ahead or under way, and when it is over
	 * @param callFrom from then on {@code phone} is there
	 * @param phone only while they may call; keep it no longer than {@code openUntil}
	 */
	@Schema(name = "Contact")
	public record Contact(UUID bookingId, UUID rideId, Role role, @Schema(types = { "string", "null" }) String firstName,
			boolean canWrite, @Schema(types = { "string", "null" }, format = "date-time") Instant openUntil,
			Instant callFrom, @Schema(types = { "string", "null" }) String phone, int unread,
			@Schema(nullable = true) Message last) {

		/** Never print the phone number. */
		@Override
		public String toString() {
			return "Contact[bookingId=" + bookingId + "]";
		}

	}

	/** @param read by the other person; always {@code false} for theirs */
	@Schema(name = "ChatMessage")
	public record Message(UUID id, boolean mine, String text, Instant at, boolean read) {
		@Override
		public String toString() {
			return "Message[id=" + id + "]";
		}
	}

	@Schema(name = "ChatTrip")
	public record Trip(String fromEn, String fromAm, String toEn, String toAm, Instant pickupAt) {
	}

	/** @param messages oldest first */
	@Schema(name = "Chat")
	public record Chat(Contact contact, Trip trip, List<Message> messages) {
	}

	@Schema(name = "NewChatMessage")
	public record NewMessage(@NotBlank @Size(max = MAX_TEXT) String text) {
		@Override
		public String toString() {
			return "NewMessage[]";
		}
	}

	/** @param until time of the last message that was on the screen */
	@Schema(name = "ChatRead")
	public record Read(@NotNull Instant until) {
	}

	/** @param passengerName and {@code driverName}: first names, empty when the account has none any more */
	@Schema(name = "ReportedChat")
	public record ReportedChat(UUID bookingId, String code, String passengerName, String driverName,
			List<ReportedMessage> messages) {
	}

	@Schema(name = "ReportedChatMessage")
	public record ReportedMessage(UUID id, Role by, String text, Instant at) {
		@Override
		public String toString() {
			return "ReportedMessage[id=" + id + "]";
		}
	}

}
