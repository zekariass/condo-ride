package com.condoride.api.fleet.infrastructure;

import java.util.List;

import com.condoride.api.fleet.application.VehicleCategories.VehicleCategory;
import org.jooq.DSLContext;

import org.springframework.stereotype.Repository;

import static com.condoride.jooq.fleet.Tables.VEHICLE_CATEGORIES;

@Repository
public class VehicleCategoryStore {

	private final DSLContext db;

	VehicleCategoryStore(DSLContext db) {
		this.db = db;
	}

	public List<VehicleCategory> findActive() {
		return db.selectFrom(VEHICLE_CATEGORIES)
			.where(VEHICLE_CATEGORIES.ACTIVE.isTrue())
			.orderBy(VEHICLE_CATEGORIES.DEFAULT_MAX_SEATS, VEHICLE_CATEGORIES.CODE)
			.fetch(row -> new VehicleCategory(row.getCode(), row.getNameEn(), row.getNameAm(),
					row.getDefaultMaxSeats()));
	}

}
