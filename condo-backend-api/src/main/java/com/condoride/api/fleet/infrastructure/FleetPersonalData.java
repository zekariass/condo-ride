package com.condoride.api.fleet.infrastructure;

import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.UUID;

import com.condoride.api.fleet.application.VehicleDetails.AuthorisationStatus;
import com.condoride.api.fleet.application.Vehicles.Status;
import com.condoride.api.platform.privacy.DataCopy;
import com.condoride.api.platform.privacy.DataCopy.Chapter;
import com.condoride.api.platform.privacy.DataCopy.Name;
import com.condoride.api.platform.privacy.DataCopy.Word;
import com.condoride.api.platform.privacy.PersonalData;
import com.condoride.api.platform.time.TimeConfig;
import org.jooq.DSLContext;

import org.springframework.stereotype.Repository;

import static com.condoride.jooq.fleet.Tables.DRIVER_VEHICLE_AUTHORISATIONS;
import static com.condoride.jooq.fleet.Tables.VEHICLES;

/**
 * A vehicle that was never approved cannot have driven anybody: it goes. The others belong to the rides they made, and
 * are retired unless somebody else drives them, so that the next owner can register the plate.
 */
@Repository
class FleetPersonalData implements PersonalData {

	private final DSLContext db;

	FleetPersonalData(DSLContext db) {
		this.db = db;
	}

	@Override
	public void erase(UUID userId, Instant now) {
		db.update(DRIVER_VEHICLE_AUTHORISATIONS)
			.set(DRIVER_VEHICLE_AUTHORISATIONS.STATUS, AuthorisationStatus.REVOKED.name())
			.set(DRIVER_VEHICLE_AUTHORISATIONS.VALID_UNTIL, LocalDate.ofInstant(now, TimeConfig.ADDIS_ABABA))
			.where(DRIVER_VEHICLE_AUTHORISATIONS.DRIVER_ID.eq(userId))
			.and(DRIVER_VEHICLE_AUTHORISATIONS.STATUS.eq(AuthorisationStatus.ACTIVE.name()))
			.execute();
		// Still driven by somebody else: theirs now.
		var driven = db.select(DRIVER_VEHICLE_AUTHORISATIONS.VEHICLE_ID)
			.from(DRIVER_VEHICLE_AUTHORISATIONS)
			.where(DRIVER_VEHICLE_AUTHORISATIONS.STATUS.eq(AuthorisationStatus.ACTIVE.name()));
		List<UUID> neverApproved = db.select(VEHICLES.ID)
			.from(VEHICLES)
			.where(VEHICLES.REGISTERED_BY.eq(userId))
			.and(VEHICLES.APPROVED_PASSENGER_SEATS.isNull())
			.and(VEHICLES.ID.notIn(driven))
			.forUpdate()
			.fetch(VEHICLES.ID);
		db.deleteFrom(DRIVER_VEHICLE_AUTHORISATIONS)
			.where(DRIVER_VEHICLE_AUTHORISATIONS.VEHICLE_ID.in(neverApproved))
			.execute();
		db.deleteFrom(VEHICLES).where(VEHICLES.ID.in(neverApproved)).execute();
		// A suspended one stays suspended: leaving does not lift that.
		db.update(VEHICLES)
			.set(VEHICLES.STATUS, Status.RETIRED.name())
			.set(VEHICLES.UPDATED_AT, now)
			.where(VEHICLES.REGISTERED_BY.eq(userId))
			.and(VEHICLES.STATUS.in(Status.PENDING.name(), Status.APPROVED.name()))
			.and(VEHICLES.ID.notIn(driven))
			.execute();
	}

	@Override
	public void copyTo(UUID userId, DataCopy copy) {
		var rows = copy.table(Chapter.VEHICLES, "plate", "make", "model", "colour", "modelYear", "seats", "status", "relation",
				"since", "until");
		db.select(VEHICLES.fields())
			.select(DRIVER_VEHICLE_AUTHORISATIONS.fields())
			.from(DRIVER_VEHICLE_AUTHORISATIONS)
			.join(VEHICLES)
			.on(VEHICLES.ID.eq(DRIVER_VEHICLE_AUTHORISATIONS.VEHICLE_ID))
			.where(DRIVER_VEHICLE_AUTHORISATIONS.DRIVER_ID.eq(userId))
			.orderBy(DRIVER_VEHICLE_AUTHORISATIONS.VALID_FROM, VEHICLES.ID)
			.forEach(row -> rows.row(
					"%s %s %s".formatted(row.get(VEHICLES.PLATE_CODE), row.get(VEHICLES.PLATE_REGION),
							row.get(VEHICLES.PLATE_NUMBER)),
					row.get(VEHICLES.MAKE), row.get(VEHICLES.MODEL),
					new Name(row.get(VEHICLES.COLOUR_EN),
							row.get(VEHICLES.COLOUR_AM) == null ? row.get(VEHICLES.COLOUR_EN) : row.get(VEHICLES.COLOUR_AM)),
					row.get(VEHICLES.MODEL_YEAR), row.get(VEHICLES.APPROVED_PASSENGER_SEATS),
					new Word(row.get(VEHICLES.STATUS)), new Word(row.get(DRIVER_VEHICLE_AUTHORISATIONS.RELATION)),
					row.get(DRIVER_VEHICLE_AUTHORISATIONS.VALID_FROM), row.get(DRIVER_VEHICLE_AUTHORISATIONS.VALID_UNTIL)));
	}

}
