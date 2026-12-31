package com.condoride.api.driver.application;

import java.time.LocalDate;
import java.util.Collection;
import java.util.HashMap;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;

import com.condoride.api.driver.application.Checklists.Checklist;
import com.condoride.api.driver.application.Checklists.Papers;
import com.condoride.api.driver.application.Checklists.VehicleDocuments;
import com.condoride.api.driver.domain.DriverProfile;
import com.condoride.api.driver.domain.DriverStatus;
import com.condoride.api.driver.infrastructure.DriverProfileStore;
import com.condoride.api.fleet.application.Vehicles;
import com.condoride.api.fleet.application.Vehicles.Status;
import com.condoride.api.fleet.application.Vehicles.VehicleView;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

/**
 * Whether a driver may offer a ride with one vehicle on one day (technical design §8.1). Stricter than
 * {@link DriverCapabilities#CAN_PUBLISH_RIDES}, which asks about today and any vehicle: every required document has to
 * be in force on the day of the ride.
 */
@Service
public class PublishEligibility {

	private final DriverProfileStore profiles;

	private final DriverPhotos photos;

	private final Checklists checklists;

	private final Vehicles vehicles;

	PublishEligibility(DriverProfileStore profiles, DriverPhotos photos, Checklists checklists, Vehicles vehicles) {
		this.profiles = profiles;
		this.photos = photos;
		this.checklists = checklists;
		this.vehicles = vehicles;
	}

	/** @param day in Addis Ababa */
	public Eligibility check(UUID driverId, UUID vehicleId, LocalDate day) {
		return profiles.find(driverId)
			.map(profile -> evaluate(profile, vehicleId, day))
			.orElse(new Eligibility(null, Blocker.DRIVER_NOT_APPROVED));
	}

	/**
	 * {@link #check} for many rides, with the same few queries however many there are. Every trip gets an answer.
	 */
	public Map<Trip, Standing> checkAll(Collection<Trip> trips) {
		if (trips.isEmpty()) {
			return Map.of();
		}
		Set<UUID> driverIds = trips.stream().map(Trip::driverId).collect(Collectors.toSet());
		Map<UUID, Papers> papers = checklists.papers(profiles.findAll(driverIds));
		Map<UUID, UUID> pictures = photos.shown(driverIds);
		Map<Trip, Standing> standings = new HashMap<>();
		for (Trip trip : trips) {
			Papers known = papers.get(trip.driverId());
			standings.computeIfAbsent(trip, missing -> known == null
					? new Standing(null, null, new Eligibility(null, Blocker.DRIVER_NOT_APPROVED))
					: new Standing(known.profile().firstName(), pictures.get(trip.driverId()),
							evaluate(checklists.of(known, trip.day()), trip.vehicleId())));
		}
		return standings;
	}

	/**
	 * {@link #check}, holding the driver and then the vehicle until the transaction ends. Two rides of the same driver
	 * or vehicle are therefore published one after the other, and neither can lose its approval in between.
	 */
	@Transactional(propagation = Propagation.MANDATORY)
	public Eligibility lockAndCheck(UUID driverId, UUID vehicleId, LocalDate day) {
		DriverProfile profile = profiles.lock(driverId).orElse(null);
		if (profile == null) {
			return new Eligibility(null, Blocker.DRIVER_NOT_APPROVED);
		}
		vehicles.lock(vehicleId);
		return evaluate(profile, vehicleId, day);
	}

	private Eligibility evaluate(DriverProfile profile, UUID vehicleId, LocalDate day) {
		return evaluate(checklists.of(profile, day), vehicleId);
	}

	private static Eligibility evaluate(Checklist checklist, UUID vehicleId) {
		VehicleDocuments vehicle = checklist.vehicles()
			.stream()
			.filter(candidate -> candidate.vehicle().id().equals(vehicleId))
			.findFirst()
			.orElse(null);
		return new Eligibility(vehicle == null ? null : vehicle.vehicle(), blocker(checklist, vehicle));
	}

	private static Blocker blocker(Checklist checklist, VehicleDocuments vehicle) {
		if (checklist.profile().status() != DriverStatus.APPROVED) {
			return Blocker.DRIVER_NOT_APPROVED;
		}
		if (!checklist.driverSlots().stream().allMatch(slot -> !slot.required() || slot.inForce())) {
			return Blocker.DRIVER_DOCUMENTS;
		}
		if (vehicle == null) {
			return Blocker.VEHICLE_NOT_LINKED;
		}
		if (vehicle.vehicle().status() != Status.APPROVED) {
			return Blocker.VEHICLE_NOT_APPROVED;
		}
		if (!vehicle.allowed()) {
			return Blocker.VEHICLE_CATEGORY;
		}
		return vehicle.documentsInForce() ? null : Blocker.VEHICLE_DOCUMENTS;
	}

	/** The first condition that is not met. */
	public enum Blocker {

		DRIVER_NOT_APPROVED,
		/** A required driver document is missing, not approved or expired on that day. */
		DRIVER_DOCUMENTS,
		/** Unknown, retired, or not a vehicle of this driver: the caller cannot tell which. */
		VEHICLE_NOT_LINKED, VEHICLE_NOT_APPROVED,
		/** The driver's operator type does not allow this vehicle category. */
		VEHICLE_CATEGORY, VEHICLE_DOCUMENTS

	}

	/** @param day the departure day in Addis Ababa */
	public record Trip(UUID driverId, UUID vehicleId, LocalDate day) {
	}

	/**
	 * @param driverFirstName as verified with the driver's documents; the only part of the name passengers see
	 * @param driverPhotoId {@code null} without a photo to show
	 */
	public record Standing(String driverFirstName, UUID driverPhotoId, Eligibility eligibility) {
	}

	/**
	 * @param vehicle {@code null} when it is not one of the driver's vehicles
	 * @param blocker {@code null} when the driver may publish
	 */
	public record Eligibility(VehicleView vehicle, Blocker blocker) {
	}

}
