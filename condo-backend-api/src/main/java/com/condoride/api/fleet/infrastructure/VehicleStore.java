package com.condoride.api.fleet.infrastructure;

import java.time.Instant;
import java.time.LocalDate;
import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.stream.Collectors;

import com.condoride.api.fleet.application.VehicleDetails.AuthorisationStatus;
import com.condoride.api.fleet.application.Vehicles.DriverRef;
import com.condoride.api.fleet.application.Vehicles.Relation;
import com.condoride.api.fleet.application.Vehicles.Status;
import com.condoride.api.fleet.domain.PlateNumbers;
import com.condoride.jooq.fleet.tables.records.DriverVehicleAuthorisationsRecord;
import com.condoride.jooq.fleet.tables.records.VehiclesRecord;
import org.jooq.Condition;
import org.jooq.DSLContext;
import org.jooq.impl.DSL;

import org.springframework.stereotype.Repository;

import static com.condoride.jooq.fleet.Tables.DRIVER_VEHICLE_AUTHORISATIONS;
import static com.condoride.jooq.fleet.Tables.VEHICLES;
import static com.condoride.jooq.fleet.Tables.VEHICLE_CATEGORIES;

/** Vehicles and the drivers authorised to drive them. */
@Repository
public class VehicleStore {

	private final DSLContext db;

	VehicleStore(DSLContext db) {
		this.db = db;
	}

	public VehiclesRecord newRecord() {
		return db.newRecord(VEHICLES);
	}

	public Optional<VehiclesRecord> find(UUID id) {
		return db.selectFrom(VEHICLES).where(VEHICLES.ID.eq(id)).fetchOptional();
	}

	public List<VehiclesRecord> findAll(Collection<UUID> ids) {
		return db.selectFrom(VEHICLES).where(VEHICLES.ID.in(ids)).fetch();
	}

	public Map<UUID, String> plates(Collection<UUID> ids) {
		return db.selectFrom(VEHICLES)
			.where(VEHICLES.ID.in(ids))
			.fetchMap(VEHICLES.ID,
					vehicle -> vehicle.getPlateCode() + " " + vehicle.getPlateRegion() + " " + vehicle.getPlateNumber());
	}

	public Optional<VehiclesRecord> lock(UUID id) {
		return db.selectFrom(VEHICLES).where(VEHICLES.ID.eq(id)).forUpdate().fetchOptional();
	}

	public void insert(VehiclesRecord vehicle) {
		db.insertInto(VEHICLES).set(vehicle).execute();
	}

	public void update(VehiclesRecord vehicle) {
		db.update(VEHICLES).set(vehicle).where(VEHICLES.ID.eq(vehicle.getId())).execute();
	}

	public boolean activeCategory(String code) {
		return db.fetchExists(VEHICLE_CATEGORIES,
				VEHICLE_CATEGORIES.CODE.eq(code).and(VEHICLE_CATEGORIES.ACTIVE.isTrue()));
	}

	/** Vehicles each of the drivers may drive on {@code today}, oldest first, with the driver's relation. */
	public List<DrivenVehicle> ofDrivers(Collection<UUID> driverIds, LocalDate today) {
		if (driverIds.isEmpty()) {
			return List.of();
		}
		return db.select(VEHICLES.fields())
			.select(DRIVER_VEHICLE_AUTHORISATIONS.DRIVER_ID, DRIVER_VEHICLE_AUTHORISATIONS.RELATION)
			.from(VEHICLES)
			.join(DRIVER_VEHICLE_AUTHORISATIONS)
			.on(DRIVER_VEHICLE_AUTHORISATIONS.VEHICLE_ID.eq(VEHICLES.ID))
			.where(DRIVER_VEHICLE_AUTHORISATIONS.DRIVER_ID.in(driverIds))
			.and(inForce(today))
			.orderBy(VEHICLES.CREATED_AT, VEHICLES.ID)
			.fetch(row -> new DrivenVehicle(row.get(DRIVER_VEHICLE_AUTHORISATIONS.DRIVER_ID), row.into(VEHICLES),
					Relation.valueOf(row.get(DRIVER_VEHICLE_AUTHORISATIONS.RELATION))));
	}

	/** The driver's relation to the vehicle, if they may drive it on {@code today}. */
	public Optional<Relation> relation(UUID driverId, UUID vehicleId, LocalDate today) {
		return db.select(DRIVER_VEHICLE_AUTHORISATIONS.RELATION)
			.from(DRIVER_VEHICLE_AUTHORISATIONS)
			.where(DRIVER_VEHICLE_AUTHORISATIONS.DRIVER_ID.eq(driverId))
			.and(DRIVER_VEHICLE_AUTHORISATIONS.VEHICLE_ID.eq(vehicleId))
			.and(inForce(today))
			.fetchOptional(row -> Relation.valueOf(row.value1()));
	}

	/** Adds an authorisation, or restores one that was revoked on the day it began. */
	public void authorise(UUID driverId, UUID vehicleId, Relation relation, LocalDate from) {
		db.insertInto(DRIVER_VEHICLE_AUTHORISATIONS)
			.set(DRIVER_VEHICLE_AUTHORISATIONS.DRIVER_ID, driverId)
			.set(DRIVER_VEHICLE_AUTHORISATIONS.VEHICLE_ID, vehicleId)
			.set(DRIVER_VEHICLE_AUTHORISATIONS.RELATION, relation.name())
			.set(DRIVER_VEHICLE_AUTHORISATIONS.VALID_FROM, from)
			.set(DRIVER_VEHICLE_AUTHORISATIONS.STATUS, AuthorisationStatus.ACTIVE.name())
			.onConflict(DRIVER_VEHICLE_AUTHORISATIONS.DRIVER_ID, DRIVER_VEHICLE_AUTHORISATIONS.VEHICLE_ID,
					DRIVER_VEHICLE_AUTHORISATIONS.VALID_FROM)
			.doUpdate()
			.set(DRIVER_VEHICLE_AUTHORISATIONS.RELATION, relation.name())
			.set(DRIVER_VEHICLE_AUTHORISATIONS.STATUS, AuthorisationStatus.ACTIVE.name())
			.setNull(DRIVER_VEHICLE_AUTHORISATIONS.VALID_UNTIL)
			.execute();
	}

	public void changeRelation(UUID driverId, UUID vehicleId, Relation relation) {
		db.update(DRIVER_VEHICLE_AUTHORISATIONS)
			.set(DRIVER_VEHICLE_AUTHORISATIONS.RELATION, relation.name())
			.where(active(driverId, vehicleId))
			.execute();
	}

	/** @return whether there was an active authorisation */
	public boolean revoke(UUID driverId, UUID vehicleId, LocalDate today) {
		return db.update(DRIVER_VEHICLE_AUTHORISATIONS)
			.set(DRIVER_VEHICLE_AUTHORISATIONS.STATUS, AuthorisationStatus.REVOKED.name())
			.set(DRIVER_VEHICLE_AUTHORISATIONS.VALID_UNTIL, today)
			.where(active(driverId, vehicleId))
			.execute() > 0;
	}

	/** Each vehicle's drivers, revoked ones included, with their latest authorisation, by vehicle id. */
	public Map<UUID, List<DriverRef>> drivers(Collection<UUID> vehicleIds) {
		if (vehicleIds.isEmpty()) {
			return Map.of();
		}
		return db.select(DRIVER_VEHICLE_AUTHORISATIONS.fields())
			.distinctOn(DRIVER_VEHICLE_AUTHORISATIONS.VEHICLE_ID, DRIVER_VEHICLE_AUTHORISATIONS.DRIVER_ID)
			.from(DRIVER_VEHICLE_AUTHORISATIONS)
			.where(DRIVER_VEHICLE_AUTHORISATIONS.VEHICLE_ID.in(vehicleIds))
			.orderBy(DRIVER_VEHICLE_AUTHORISATIONS.VEHICLE_ID, DRIVER_VEHICLE_AUTHORISATIONS.DRIVER_ID,
					DRIVER_VEHICLE_AUTHORISATIONS.VALID_FROM.desc())
			.fetchInto(DRIVER_VEHICLE_AUTHORISATIONS)
			.stream()
			.collect(Collectors.groupingBy(DriverVehicleAuthorisationsRecord::getVehicleId,
					Collectors.mapping(row -> new DriverRef(row.getDriverId(), Relation.valueOf(row.getRelation()),
							AuthorisationStatus.ACTIVE.name().equals(row.getStatus())), Collectors.toList())));
	}

	/**
	 * Admin list, oldest first, after {@code (afterCreatedAt, afterId)}.
	 *
	 * @param query part of a plate, make or model; {@code null} for all
	 */
	public List<VehiclesRecord> page(Status status, String query, Instant afterCreatedAt, UUID afterId, int limit) {
		Condition condition = DSL.noCondition();
		if (status != null) {
			condition = condition.and(VEHICLES.STATUS.eq(status.name()));
		}
		if (query != null) {
			Condition matches = VEHICLES.MAKE.concat(DSL.inline(" "), VEHICLES.MODEL).containsIgnoreCase(query);
			String plate = PlateNumbers.searchKey(query);
			if (!plate.isEmpty()) {
				matches = matches
					.or(DSL.concat(VEHICLES.PLATE_CODE, VEHICLES.PLATE_REGION, VEHICLES.PLATE_NUMBER).contains(plate));
			}
			condition = condition.and(matches);
		}
		if (afterId != null) {
			condition = condition.and(DSL.row(VEHICLES.CREATED_AT, VEHICLES.ID).gt(afterCreatedAt, afterId));
		}
		return db.selectFrom(VEHICLES)
			.where(condition)
			.orderBy(VEHICLES.CREATED_AT, VEHICLES.ID)
			.limit(limit)
			.fetch();
	}

	private static Condition active(UUID driverId, UUID vehicleId) {
		return DRIVER_VEHICLE_AUTHORISATIONS.DRIVER_ID.eq(driverId)
			.and(DRIVER_VEHICLE_AUTHORISATIONS.VEHICLE_ID.eq(vehicleId))
			.and(DRIVER_VEHICLE_AUTHORISATIONS.STATUS.eq(AuthorisationStatus.ACTIVE.name()));
	}

	private static Condition inForce(LocalDate today) {
		return DRIVER_VEHICLE_AUTHORISATIONS.STATUS.eq(AuthorisationStatus.ACTIVE.name())
			.and(DRIVER_VEHICLE_AUTHORISATIONS.VALID_FROM.le(today))
			.and(DRIVER_VEHICLE_AUTHORISATIONS.VALID_UNTIL.isNull()
				.or(DRIVER_VEHICLE_AUTHORISATIONS.VALID_UNTIL.ge(today)));
	}

	public record DrivenVehicle(UUID driverId, VehiclesRecord vehicle, Relation relation) {
	}

}
