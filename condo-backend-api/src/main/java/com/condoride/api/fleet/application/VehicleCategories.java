package com.condoride.api.fleet.application;

import java.util.List;

import com.condoride.api.fleet.infrastructure.VehicleCategoryStore;

import org.springframework.stereotype.Service;

/** Vehicle categories (product requirements §9.1): reference data seeded by migration, read by every client. */
@Service
public class VehicleCategories {

	private final VehicleCategoryStore store;

	VehicleCategories(VehicleCategoryStore store) {
		this.store = store;
	}

	/** Active categories, smallest first. */
	public List<VehicleCategory> active() {
		return store.findActive();
	}

	/**
	 * @param defaultMaxSeats a default for new vehicles only; each vehicle's approved capacity comes from verification
	 */
	public record VehicleCategory(String code, String nameEn, String nameAm, int defaultMaxSeats) {
	}

}
