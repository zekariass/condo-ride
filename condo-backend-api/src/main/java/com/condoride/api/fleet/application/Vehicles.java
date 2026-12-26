package com.condoride.api.fleet.application;

import java.time.Instant;
import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

/**
 * Vehicles as other modules see them. The driver module depends on fleet, never the other way round: it owns the
 * verification documents, so it checks them and then calls {@link #approve} or {@link #reject}.
 */
public interface Vehicles {

	Optional<VehicleView> find(UUID vehicleId);

	/**
	 * Locks the vehicle until the transaction ends, so its details cannot change between checking its documents and
	 * deciding. Requires an active transaction.
	 */
	Optional<VehicleView> lock(UUID vehicleId);

	/** Vehicles this driver is currently authorised to drive, oldest first. */
	List<VehicleView> ofDriver(UUID driverId);

	/** {@link #ofDriver} for several drivers at once, by driver id; drivers without a vehicle are left out. */
	Map<UUID, List<VehicleView>> ofDrivers(Collection<UUID> driverIds);

	/** For lists: the plate as people read it, by vehicle id; unknown ids are left out. One query. */
	Map<UUID, String> plates(Collection<UUID> vehicleIds);

	/** With their drivers; unknown ids are left out. */
	List<VehicleView> all(Collection<UUID> vehicleIds);

	/** Sets the approved seats and status, with an audit row. Requires an active transaction. */
	VehicleView approve(UUID vehicleId, int passengerSeats, UUID staffId);

	/** Rejects with a reason the driver sees, with an audit row. Requires an active transaction. */
	VehicleView reject(UUID vehicleId, String reason, UUID staffId);

	enum Status {

		PENDING, APPROVED, REJECTED, SUSPENDED, RETIRED

	}

	enum Relation {

		OWNER, AUTHORISED_DRIVER

	}

	/**
	 * {@code relation} is set when the vehicle was looked up through a driver. A document reviewed before
	 * {@code detailsChangedAt} was checked against other details and no longer counts. Only {@code registeredBy} may
	 * replace the vehicle's own documents.
	 */
	record VehicleView(UUID id, String categoryCode, String plateCode, String plateRegion, String plateNumber,
			String make, String model, String colourEn, String colourAm, Integer modelYear, Relation relation,
			Status status, Integer approvedPassengerSeats, String reviewNote, List<DriverRef> drivers,
			Instant createdAt, Instant detailsChangedAt, UUID registeredBy) {
	}

	/** A driver linked to the vehicle; {@code active} is false once the authorisation was revoked. */
	record DriverRef(UUID driverId, Relation relation, boolean active) {
	}

}
