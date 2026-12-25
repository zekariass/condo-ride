package com.condoride.api.fleet.application;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

import com.condoride.api.fleet.application.Vehicles.DriverRef;
import com.condoride.api.fleet.application.Vehicles.Relation;
import com.condoride.api.fleet.application.Vehicles.Status;
import com.condoride.api.fleet.application.Vehicles.VehicleView;
import io.swagger.v3.oas.annotations.media.Schema;

/** The vehicle objects of the API (API specification §2.5, §2.9.4). */
public final class VehicleDetails {

	private VehicleDetails() {
	}

	/**
	 * What a driver sees of a vehicle they may drive; other drivers of it are left out.
	 *
	 * @param reviewNote why the vehicle was rejected or, while it is SUSPENDED, why it was suspended
	 * @param registeredByMe false for a driver who was linked to somebody else's vehicle: they cannot change it
	 */
	@Schema(name = "Vehicle")
	public record Vehicle(UUID id, String categoryCode, String plateCode, String plateRegion, String plateNumber,
			String make, String model, String colourEn, @Schema(types = { "string", "null" }) String colourAm,
			int modelYear, Relation relation, Status status,
			@Schema(types = { "integer", "null" }) Integer approvedPassengerSeats,
			@Schema(types = { "string", "null" }) String reviewNote, boolean registeredByMe) {

		public static Vehicle of(VehicleView view, UUID driverId) {
			return new Vehicle(view.id(), view.categoryCode(), view.plateCode(), view.plateRegion(),
					view.plateNumber(), view.make(), view.model(), view.colourEn(), view.colourAm(), view.modelYear(),
					view.relation(), view.status(), view.approvedPassengerSeats(), view.reviewNote(),
					view.registeredBy().equals(driverId));
		}

	}

	/**
	 * What staff see.
	 *
	 * @param relation the relation of the driver who registered the vehicle
	 */
	@Schema(name = "AdminVehicle")
	public record AdminVehicle(UUID id, String categoryCode, String plateCode, String plateRegion, String plateNumber,
			String make, String model, String colourEn, @Schema(types = { "string", "null" }) String colourAm,
			int modelYear, Relation relation, Status status,
			@Schema(types = { "integer", "null" }) Integer approvedPassengerSeats,
			@Schema(types = { "string", "null" }) String reviewNote, List<VehicleDriver> drivers, Instant createdAt) {

		/** Takes any view of the vehicle: {@code relation} is read from its drivers. */
		public static AdminVehicle of(VehicleView view) {
			Relation registrant = view.drivers()
				.stream()
				.filter(driver -> driver.driverId().equals(view.registeredBy()))
				.map(DriverRef::relation)
				.findFirst()
				.orElseThrow();
			return new AdminVehicle(view.id(), view.categoryCode(), view.plateCode(), view.plateRegion(),
					view.plateNumber(), view.make(), view.model(), view.colourEn(), view.colourAm(), view.modelYear(),
					registrant, view.status(), view.approvedPassengerSeats(), view.reviewNote(),
					view.drivers().stream().map(VehicleDriver::of).toList(), view.createdAt());
		}

	}

	/** A driver's latest authorisation for the vehicle. */
	@Schema(name = "VehicleDriver")
	public record VehicleDriver(UUID driverId, Relation relation, AuthorisationStatus status) {

		static VehicleDriver of(DriverRef driver) {
			return new VehicleDriver(driver.driverId(), driver.relation(),
					driver.active() ? AuthorisationStatus.ACTIVE : AuthorisationStatus.REVOKED);
		}

	}

	@Schema(name = "VehicleAuthorisationStatus")
	public enum AuthorisationStatus {

		ACTIVE, REVOKED

	}

}
