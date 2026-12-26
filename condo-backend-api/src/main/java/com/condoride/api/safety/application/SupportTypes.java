package com.condoride.api.safety.application;

import java.time.Instant;
import java.util.Arrays;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;

import com.condoride.api.ride.application.LiveViews.AdminRide;
import com.condoride.api.safety.application.DeskViews.IncidentTrip;
import com.condoride.api.safety.application.DeskViews.Role;
import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

/** Help requests and reports, for users (API specification §2.6) and for staff (§2.9.11). */
public final class SupportTypes {

	static final int MAX_TEXT = 2000;

	private SupportTypes() {
	}

	/** Who answers. */
	@Schema(name = "SupportDesk")
	public enum Desk {

		SUPPORT, SAFETY;

		Set<Topic> topics() {
			return Arrays.stream(Topic.values()).filter(topic -> topic.desk == this).collect(Collectors.toSet());
		}

	}

	@Schema(name = "SupportTopic")
	public enum Topic {

		LOST_ITEM(Desk.SUPPORT), PAYMENT(Desk.SUPPORT), TRIP(Desk.SUPPORT), ACCOUNT(Desk.SUPPORT), OTHER(Desk.SUPPORT),
		ACCIDENT(Desk.SAFETY), HARASSMENT(Desk.SAFETY), UNSAFE_DRIVING(Desk.SAFETY);

		private final Desk desk;

		Topic(Desk desk) {
			this.desk = desk;
		}

		public Desk desk() {
			return desk;
		}

	}

	@Schema(name = "SupportCaseStatus")
	public enum Status {
		/** The user waits for an answer. */
		OPEN,
		/** Staff wrote last. */
		ANSWERED, CLOSED
	}

	@Schema(name = "SupportOutcome")
	public enum Outcome {
		SOLVED, NOT_SOLVED, DUPLICATE
	}

	// ------------------------------------------------------------------------------------------------ users

	/**
	 * @param role in which the user asks: a driver can also be a passenger
	 * @param bookingId my booking, when I ask as a passenger about a trip
	 * @param rideId my ride, when I ask as a driver about a trip
	 */
	@Schema(name = "NewSupportCase")
	public record NewCase(@NotNull Topic topic, @NotNull Role role, @Schema(nullable = true) UUID bookingId,
			@Schema(nullable = true) UUID rideId, @NotBlank @Size(max = MAX_TEXT) String message) {
		@Override
		public String toString() {
			return "NewCase[topic=" + topic + "]";
		}
	}

	@Schema(name = "SupportText")
	public record NewText(@NotBlank @Size(max = MAX_TEXT) String text) {
		@Override
		public String toString() {
			return "NewText[]";
		}
	}

	/** @param canReply also for a while after closing: writing then opens it again */
	@Schema(name = "SupportCase")
	public record CaseView(UUID id, String code, Topic topic, Status status, @Schema(nullable = true) CaseTrip trip,
			Instant createdAt, Instant lastMessageAt, boolean canReply) {
	}

	/** @param code of the booking; absent for a driver's ride */
	@Schema(name = "SupportCaseTrip")
	public record CaseTrip(@Schema(types = { "string", "null" }, format = "uuid") UUID bookingId, UUID rideId,
			@Schema(types = { "string", "null" }) String code, String fromEn, String fromAm, String toEn, String toAm,
			Instant departureAt) {
	}

	/** @param mine written by the user, not by Condo Ride */
	@Schema(name = "SupportMessage")
	public record Message(UUID id, boolean mine, String text, Instant at) {
	}

	/** @param messages oldest first */
	@Schema(name = "SupportConversation")
	public record Conversation(CaseView supportCase, List<Message> messages) {
	}

	// ------------------------------------------------------------------------------------------------ staff

	/** @param oldestWaitingSince absent when nobody waits */
	@Schema(name = "SupportSummary")
	public record Summary(int waiting, int waitingForSafety,
			@Schema(types = { "string", "null" }, format = "date-time") Instant oldestWaitingSince) {
	}

	/**
	 * @param reporterName empty when the account has none
	 * @param waitingSince the user waits for an answer; absent otherwise
	 * @param assignedTo name of the staff member who takes care of it
	 */
	@Schema(name = "AdminSupportCase")
	public record Item(UUID id, String code, Topic topic, Desk desk, Status status, Role reporterRole,
			String reporterName, Instant createdAt, Instant lastMessageAt,
			@Schema(types = { "string", "null" }, format = "date-time") Instant waitingSince,
			@Schema(types = { "string", "null" }) String assignedTo,
			@Schema(types = { "string", "null" }) Outcome outcome,
			@Schema(types = { "string", "null" }, format = "date-time") Instant closedAt) {
	}

	/** @param mine assigned to me */
	@Schema(name = "AdminSupportCaseDetail")
	public record Detail(Item supportCase, boolean mine, String reporterPhoneMasked,
			@Schema(nullable = true) AdminRide ride, @Schema(nullable = true) IncidentTrip trip, List<Entry> entries) {
	}

	/**
	 * @param by name of the staff member, or of the user
	 * @param text the new topic for MOVED; absent for TAKEN
	 */
	@Schema(name = "AdminSupportEntry")
	public record Entry(UUID id, @Schema(allowableValues = { "MESSAGE", "NOTE", "TAKEN", "MOVED", "CLOSED" }) String type,
			boolean byStaff, String by, @Schema(types = { "string", "null" }) String text, Instant at) {
	}

	@Schema(name = "SupportCaseContacts")
	public record CaseContacts(DeskViews.Person reporter, @Schema(nullable = true) DeskViews.Person driver) {
	}

	@Schema(name = "SupportMove")
	public record Move(@NotNull Topic topic) {
	}

	/** @param note for colleagues, never shown to the user */
	@Schema(name = "SupportClosing")
	public record Closing(@NotNull Outcome outcome, @NotBlank @Size(max = MAX_TEXT) String note) {
		@Override
		public String toString() {
			return "Closing[outcome=" + outcome + "]";
		}
	}

}
