package com.condoride.api.driver.application;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.function.UnaryOperator;

import com.condoride.api.driver.application.Checklists.VehicleDocuments;
import com.condoride.api.driver.domain.DriverProfile;
import com.condoride.api.driver.infrastructure.DriverProfileStore;
import com.condoride.api.fleet.application.VehicleCategories;
import com.condoride.api.fleet.application.VehicleCategories.VehicleCategory;
import com.condoride.api.fleet.application.VehicleDetails.AdminVehicle;
import com.condoride.api.fleet.application.Vehicles;
import com.condoride.api.fleet.application.Vehicles.DriverRef;
import com.condoride.api.fleet.application.Vehicles.Status;
import com.condoride.api.fleet.application.Vehicles.VehicleView;
import com.condoride.api.platform.web.problem.ApiException;
import com.condoride.api.platform.web.problem.ErrorCode;
import com.condoride.api.platform.web.problem.FieldErrors;

import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * Vehicle decisions. They live here because the documents do; fleet stores the outcome and writes the audit row.
 */
@Service
public class VehicleReview {

	private final Vehicles vehicles;

	private final VehicleCategories categories;

	private final DriverProfileStore profiles;

	private final Checklists checklists;

	private final TransactionTemplate tx;

	VehicleReview(Vehicles vehicles, VehicleCategories categories, DriverProfileStore profiles,
			Checklists checklists, TransactionTemplate tx) {
		this.vehicles = vehicles;
		this.categories = categories;
		this.profiles = profiles;
		this.checklists = checklists;
		this.tx = tx;
	}

	public AdminVehicle approve(Actor actor, UUID vehicleId, int passengerSeats) {
		return decide(vehicleId, vehicle -> {
			categories.active()
				.stream()
				.filter(category -> category.code().equals(vehicle.categoryCode()))
				.mapToInt(VehicleCategory::defaultMaxSeats)
				.findFirst()
				.ifPresent(max -> {
					if (passengerSeats > max) {
						throw FieldErrors.of("passengerSeats", "must be between 1 and " + max);
					}
				});
			List<String> blockers = blockers(vehicle);
			if (!blockers.isEmpty()) {
				throw DriverReview.blocked("problem.vehicle.approvalBlocked", blockers);
			}
			return vehicles.approve(vehicleId, passengerSeats, actor.id());
		});
	}

	public AdminVehicle reject(Actor actor, UUID vehicleId, String reason) {
		return decide(vehicleId, vehicle -> vehicles.reject(vehicleId, reason, actor.id()));
	}

	private AdminVehicle decide(UUID vehicleId, UnaryOperator<VehicleView> decision) {
		return tx.execute(status -> {
			VehicleView vehicle = vehicles.lock(vehicleId)
				.orElseThrow(() -> new ApiException(ErrorCode.NOT_FOUND));
			if (vehicle.status() != Status.PENDING) {
				throw new ApiException(ErrorCode.INVALID_STATE, "problem.vehicle.notPending", vehicle.status());
			}
			return AdminVehicle.of(decision.apply(vehicle));
		});
	}

	/**
	 * What the operator type of the driver who registered the vehicle asks for, or of every active driver when that one
	 * is gone. A second driver's own authorisation matters for that driver only, not for the vehicle.
	 */
	private List<String> blockers(VehicleView vehicle) {
		List<String> blockers = new ArrayList<>();
		List<DriverRef> active = vehicle.drivers().stream().filter(DriverRef::active).toList();
		List<DriverRef> registrant = active.stream()
			.filter(ref -> ref.driverId().equals(vehicle.registeredBy()))
			.toList();
		List<DriverRef> drivers = registrant.isEmpty() ? active : registrant;
		if (drivers.isEmpty()) {
			blockers.add(checklists.text("driver.blocker.noDriver"));
		}
		for (DriverRef ref : drivers) {
			DriverProfile driver = profiles.find(ref.driverId()).orElse(null);
			if (driver == null) {
				blockers.add(checklists.text("driver.blocker.noDriver"));
				continue;
			}
			VehicleDocuments checked = checklists.ofVehicle(driver, vehicle, ref.relation());
			if (!checked.allowed()) {
				blockers.add(checklists.text("driver.blocker.category"));
			}
			blockers.addAll(checklists.blockers(checked.slots(), null, checklists.today()));
		}
		return blockers.stream().distinct().toList();
	}

}
