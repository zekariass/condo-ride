package com.condoride.api.safety.application;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

import com.condoride.api.booking.application.BookingStatus;
import com.condoride.api.geo.application.LatLng;
import com.condoride.api.ride.application.LiveViews.AdminRide;
import com.condoride.api.ride.application.LiveViews.LivePosition;
import com.condoride.api.safety.application.SosTypes.Status;
import com.condoride.api.safety.application.SosTypes.TextStatus;
import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

/** Incidents as the safety desk sees them (API specification §2.9.10). */
public final class DeskViews {

	private DeskViews() {
	}

	@Schema(name = "IncidentKind")
	public enum Kind {

		SOS, ACCIDENT, HARASSMENT, UNSAFE_DRIVING, OTHER

	}

	@Schema(name = "IncidentRole")
	public enum Role {

		PASSENGER, DRIVER

	}

	@Schema(name = "IncidentOutcome")
	public enum Outcome {

		/** We could help, or they helped themselves. */
		HELPED,
		/** Police, ambulance or fire service took over. */
		AUTHORITIES, FALSE_ALARM, OTHER

	}

	/** @param oldestOpenAt absent when nothing is open */
	@Schema(name = "IncidentSummary")
	public record Summary(int open, int inProgress,
			@Schema(types = { "string", "null" }, format = "date-time") Instant oldestOpenAt) {
	}

	/**
	 * @param reporterName empty when the account has none
	 * @param handledBy name of the staff member who took it
	 */
	@Schema(name = "IncidentItem")
	public record Item(UUID id, Kind kind, Status status, Role reporterRole, String reporterName, AdminRide ride,
			Instant raisedAt, @Schema(types = { "string", "null" }, format = "date-time") Instant safeAt,
			@Schema(types = { "string", "null" }) String handledBy,
			@Schema(types = { "string", "null" }, format = "date-time") Instant takenAt,
			@Schema(types = { "string", "null" }) Outcome outcome,
			@Schema(types = { "string", "null" }, format = "date-time") Instant closedAt) {
	}

	/**
	 * @param phoneLocation where the phone of the person was last, {@code vehicle} where the vehicle was
	 * @param trip of the reporter; absent for a driver
	 */
	@Schema(name = "Incident")
	public record Detail(Item incident, String reporterPhoneMasked, @Schema(nullable = true) PhoneLocation phoneLocation,
			@Schema(nullable = true) LivePosition vehicle, @Schema(nullable = true) IncidentTrip trip,
			List<IncidentText> texts, List<Entry> entries, Instant serverTime) {
	}

	@Schema(name = "PhoneLocation")
	public record PhoneLocation(LatLng point, @Schema(types = { "number", "null" }) Double accuracyM, Instant at) {
	}

	@Schema(name = "IncidentTrip")
	public record IncidentTrip(UUID bookingId, String code, BookingStatus status, int seats, String fromEn, String toEn,
			Instant pickupAt, Instant dropoffAt) {
	}

	/** @param contactName absent for the phones of the safety desk */
	@Schema(name = "IncidentText")
	public record IncidentText(@Schema(allowableValues = { "CONTACT_SOS", "CONTACT_SAFE", "DESK_SOS" }) String type,
			@Schema(types = { "string", "null" }) String contactName, TextStatus status,
			@Schema(types = { "string", "null" }, format = "date-time") Instant sentAt) {
	}

	/** @param by name of the staff member, or of the reporter */
	@Schema(name = "IncidentEntry")
	public record Entry(UUID id,
			@Schema(allowableValues = { "RAISED", "CALLED_AGAIN", "SAFE", "TAKEN", "NOTE", "CLOSED" }) String type,
			boolean byStaff, String by, @Schema(types = { "string", "null" }) String note, Instant at) {
	}

	/** Full phone numbers. Every reading is in the audit log. */
	@Schema(name = "IncidentContacts")
	public record Contacts(Person reporter, Person driver, List<Person> trustedContacts) {
	}

	@Schema(name = "IncidentPerson")
	public record Person(String name,
			@Schema(types = { "string", "null" }, description = "null when the account was deleted") String phone) {

		@Override
		public String toString() {
			return "Person[]";
		}

	}

	@Schema(name = "IncidentNote")
	public record NewNote(@NotBlank @Size(max = 1000) String note) {

		@Override
		public String toString() {
			return "NewNote[]";
		}

	}

	@Schema(name = "IncidentClosing")
	public record Closing(@NotNull Outcome outcome, @NotBlank @Size(max = 1000) String note) {

		@Override
		public String toString() {
			return "Closing[outcome=" + outcome + "]";
		}

	}

}
