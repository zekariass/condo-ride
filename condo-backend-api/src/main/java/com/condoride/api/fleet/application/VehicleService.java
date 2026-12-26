package com.condoride.api.fleet.application;

import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.Year;
import java.time.ZoneId;
import java.time.format.DateTimeParseException;
import java.time.temporal.ChronoUnit;
import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.function.Supplier;
import java.util.stream.Collectors;

import com.condoride.api.admin.application.AuditEntry;
import com.condoride.api.admin.application.AuditTrail;
import com.condoride.api.fleet.application.VehicleDetails.AdminVehicle;
import com.condoride.api.fleet.application.VehicleDetails.Vehicle;
import com.condoride.api.fleet.domain.PlateNumbers;
import com.condoride.api.fleet.infrastructure.VehicleStore;
import com.condoride.api.fleet.infrastructure.VehicleStore.DrivenVehicle;
import com.condoride.api.platform.id.Ids;
import com.condoride.api.platform.ratelimit.RateLimiter;
import com.condoride.api.platform.web.paging.CursorPage;
import com.condoride.api.platform.web.paging.Cursors;
import com.condoride.api.platform.web.problem.ApiException;
import com.condoride.api.platform.web.problem.ErrorCode;
import com.condoride.api.platform.web.problem.FieldErrors;
import com.condoride.jooq.fleet.tables.records.VehiclesRecord;

import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * Vehicles (database design §5): registration by drivers, decisions by staff.
 *
 * <p><b>One vehicle, several drivers.</b> The driver who registers a vehicle is linked to it and is the only driver
 * who may change it. A plate that is already registered is refused for everyone else, whatever relation they claim,
 * with an answer that says nothing about the vehicle or its drivers; nothing is stored. A second driver of the same
 * vehicle is added by a verification officer ({@link #addDriver}) who has seen the owner's authorisation, so nobody
 * attaches themselves to somebody else's vehicle.
 *
 * <p>Status: PENDING → APPROVED | REJECTED; REJECTED → PENDING when the driver changes it (or → APPROVED if the
 * officer reconsiders); APPROVED ↔ SUSPENDED. Every change locks the vehicle row and writes one audit row.
 */
@Service
public class VehicleService implements Vehicles {

	public static final int MIN_MODEL_YEAR = 1980;

	public static final int MAX_SEATS = 60;

	private static final ZoneId ADDIS_ABABA = ZoneId.of("Africa/Addis_Ababa");

	private static final String TARGET = "VEHICLE";

	private final VehicleStore vehicles;

	private final AuditTrail audit;

	private final RateLimiter rateLimiter;

	private final FleetProperties properties;

	private final TransactionTemplate tx;

	private final Clock clock;

	VehicleService(VehicleStore vehicles, AuditTrail audit, RateLimiter rateLimiter, FleetProperties properties,
			TransactionTemplate tx, Clock clock) {
		this.vehicles = vehicles;
		this.audit = audit;
		this.rateLimiter = rateLimiter;
		this.properties = properties;
		this.tx = tx;
		this.clock = clock;
	}

	// ---------------------------------------------------------------------------------------------- other modules

	@Override
	public Optional<VehicleView> find(UUID vehicleId) {
		return vehicles.find(vehicleId).map(row -> view(row, null));
	}

	@Override
	@Transactional(propagation = Propagation.MANDATORY)
	public Optional<VehicleView> lock(UUID vehicleId) {
		return vehicles.lock(vehicleId).map(row -> view(row, null));
	}

	@Override
	public List<VehicleView> ofDriver(UUID driverId) {
		return ofDrivers(List.of(driverId)).getOrDefault(driverId, List.of());
	}

	@Override
	public Map<UUID, String> plates(Collection<UUID> vehicleIds) {
		return vehicles.plates(vehicleIds);
	}

	@Override
	public List<VehicleView> all(Collection<UUID> vehicleIds) {
		if (vehicleIds.isEmpty()) {
			return List.of();
		}
		Map<UUID, List<DriverRef>> drivers = vehicles.drivers(vehicleIds);
		return vehicles.findAll(vehicleIds)
			.stream()
			.map(row -> view(row, null, drivers.getOrDefault(row.getId(), List.of())))
			.toList();
	}

	@Override
	public Map<UUID, List<VehicleView>> ofDrivers(Collection<UUID> driverIds) {
		List<DrivenVehicle> rows = vehicles.ofDrivers(driverIds, today());
		Map<UUID, List<DriverRef>> drivers = vehicles
			.drivers(rows.stream().map(row -> row.vehicle().getId()).distinct().toList());
		return rows.stream()
			.collect(Collectors.groupingBy(DrivenVehicle::driverId, Collectors.mapping(
					row -> view(row.vehicle(), row.relation(), drivers.getOrDefault(row.vehicle().getId(), List.of())),
					Collectors.toList())));
	}

	@Override
	@Transactional(propagation = Propagation.MANDATORY)
	public VehicleView approve(UUID vehicleId, int passengerSeats, UUID staffId) {
		if (passengerSeats < 1 || passengerSeats > MAX_SEATS) {
			throw FieldErrors.of("passengerSeats", "must be between 1 and " + MAX_SEATS);
		}
		VehiclesRecord row = lockIn(vehicleId, Status.PENDING, Status.REJECTED);
		VehicleView before = view(row, null);
		row.setStatus(Status.APPROVED.name())
			.setApprovedPassengerSeats((short) passengerSeats)
			.setReviewNote(null)
			.setUpdatedAt(clock.instant());
		// A rejected vehicle gave its plate free; somebody may have registered it since.
		plateGuarded(() -> new ApiException(ErrorCode.INVALID_STATE, "problem.vehicle.plateInUse"), () -> {
			vehicles.update(row);
			return null;
		});
		VehicleView after = view(row, null);
		audit.record(byStaff(staffId, "VEHICLE_APPROVED", vehicleId).before(before).after(after));
		return after;
	}

	@Override
	@Transactional(propagation = Propagation.MANDATORY)
	public VehicleView reject(UUID vehicleId, String reason, UUID staffId) {
		String note = requireReason(reason);
		VehiclesRecord row = lockIn(vehicleId, Status.PENDING);
		VehicleView before = view(row, null);
		row.setStatus(Status.REJECTED.name()).setReviewNote(note).setUpdatedAt(clock.instant());
		vehicles.update(row);
		VehicleView after = view(row, null);
		audit.record(byStaff(staffId, "VEHICLE_REJECTED", vehicleId).before(before).after(after).reason(note));
		return after;
	}

	// ---------------------------------------------------------------------------------------------- the driver

	/** {@code POST /v1/driver/vehicles}: a PENDING vehicle linked to the caller. */
	public Vehicle register(UUID driverId, VehicleInput input) {
		countPlateCheck(driverId);
		// Microseconds, as stored, so the time in the answer equals the one read later.
		Instant now = clock.instant().truncatedTo(ChronoUnit.MICROS);
		VehiclesRecord row = vehicles.newRecord()
			.setId(Ids.newId())
			.setStatus(Status.PENDING.name())
			.setRegisteredBy(driverId)
			.setCreatedAt(now);
		apply(input, row, now);
		return plateGuarded(VehicleService::plateRefused, () -> tx.execute(status -> {
			vehicles.insert(row);
			vehicles.authorise(driverId, row.getId(), input.relation(), today());
			VehicleView view = view(row, input.relation());
			audit.record(byDriver(driverId, "VEHICLE_REGISTERED", row.getId()).after(view));
			return Vehicle.of(view, driverId);
		}));
	}

	/**
	 * {@code PATCH /v1/driver/vehicles/{id}}, while PENDING or REJECTED; a REJECTED vehicle returns to PENDING.
	 * {@code null} members keep their value. A vehicle the caller may not drive is {@code NOT_FOUND}; one that
	 * somebody else registered is {@code NOT_OWNER}.
	 */
	public Vehicle change(UUID driverId, UUID vehicleId, VehicleInput changes) {
		countPlateCheck(driverId);
		return plateGuarded(VehicleService::plateRefused, () -> tx.execute(status -> {
			VehiclesRecord row = vehicles.lock(vehicleId).orElseThrow(() -> new ApiException(ErrorCode.NOT_FOUND));
			Relation relation = vehicles.relation(driverId, vehicleId, today())
				.orElseThrow(() -> new ApiException(ErrorCode.NOT_FOUND));
			if (!row.getRegisteredBy().equals(driverId)) {
				throw new ApiException(ErrorCode.NOT_OWNER);
			}
			Status current = Status.valueOf(row.getStatus());
			if (current != Status.PENDING && current != Status.REJECTED) {
				throw new ApiException(ErrorCode.INVALID_STATE, "problem.vehicle.notEditable");
			}
			VehicleView before = view(row, relation);
			apply(changes, row, clock.instant());
			row.setStatus(Status.PENDING.name()).setReviewNote(null);
			vehicles.update(row);
			Relation newRelation = changes.relation() == null ? relation : changes.relation();
			if (newRelation != relation) {
				vehicles.changeRelation(driverId, vehicleId, newRelation);
			}
			VehicleView after = view(row, newRelation);
			audit.record(byDriver(driverId, "VEHICLE_UPDATED", vehicleId).before(before).after(after));
			return Vehicle.of(after, driverId);
		}));
	}

	// ---------------------------------------------------------------------------------------------- staff

	/** {@code GET /admin/v1/vehicles}, oldest first. */
	public CursorPage<AdminVehicle> page(Status status, String query, String cursor, Integer limit) {
		int size = Cursors.limit(limit);
		Instant afterCreatedAt = null;
		UUID afterId = null;
		if (cursor != null && !cursor.isBlank()) {
			List<String> parts = Cursors.decode(cursor, 2);
			try {
				afterCreatedAt = Instant.parse(parts.get(0));
				afterId = UUID.fromString(parts.get(1));
			}
			catch (DateTimeParseException | IllegalArgumentException ex) {
				throw new ApiException(ErrorCode.VALIDATION_FAILED, "problem.cursor.invalid");
			}
		}
		String text = query == null || query.isBlank() ? null : query.strip();
		List<VehiclesRecord> rows = vehicles.page(status, text, afterCreatedAt, afterId, size + 1);
		if (rows.size() <= size) {
			return CursorPage.last(adminViews(rows));
		}
		List<VehiclesRecord> items = rows.subList(0, size);
		VehiclesRecord last = items.getLast();
		return new CursorPage<>(adminViews(items),
				Cursors.encode(last.getCreatedAt().toString(), last.getId().toString()));
	}

	/** The staff view of one vehicle. */
	public AdminVehicle details(UUID vehicleId) {
		return vehicles.find(vehicleId).map(this::adminView).orElseThrow(() -> new ApiException(ErrorCode.NOT_FOUND));
	}

	/** APPROVED → SUSPENDED, with a reason the drivers see. */
	public AdminVehicle suspend(UUID vehicleId, String reason, UUID staffId) {
		String note = requireReason(reason);
		return tx.execute(status -> {
			VehiclesRecord row = lockIn(vehicleId, Status.APPROVED);
			AdminVehicle before = adminView(row);
			row.setStatus(Status.SUSPENDED.name()).setSuspensionReason(note).setUpdatedAt(clock.instant());
			vehicles.update(row);
			AdminVehicle after = adminView(row);
			audit.record(byStaff(staffId, "VEHICLE_SUSPENDED", vehicleId).before(before).after(after).reason(note));
			return after;
		});
	}

	/** SUSPENDED → APPROVED, with the seats approved before. */
	public AdminVehicle reinstate(UUID vehicleId, UUID staffId) {
		return tx.execute(status -> {
			VehiclesRecord row = lockIn(vehicleId, Status.SUSPENDED);
			AdminVehicle before = adminView(row);
			row.setStatus(Status.APPROVED.name()).setSuspensionReason(null).setUpdatedAt(clock.instant());
			vehicles.update(row);
			AdminVehicle after = adminView(row);
			audit.record(byStaff(staffId, "VEHICLE_REINSTATED", vehicleId).before(before).after(after));
			return after;
		});
	}

	/**
	 * Lets another driver drive an APPROVED vehicle, as AUTHORISED_DRIVER, after an officer has checked the owner's
	 * authorisation.
	 */
	public AdminVehicle addDriver(UUID vehicleId, UUID driverId, String reason, UUID staffId) {
		String note = requireReason(reason);
		return tx.execute(status -> {
			VehiclesRecord row = lockIn(vehicleId, Status.APPROVED);
			if (vehicles.relation(driverId, vehicleId, today()).isPresent()) {
				throw new ApiException(ErrorCode.INVALID_STATE, "problem.vehicle.alreadyLinked");
			}
			AdminVehicle before = adminView(row);
			try {
				vehicles.authorise(driverId, vehicleId, Relation.AUTHORISED_DRIVER, today());
			}
			catch (DataIntegrityViolationException ex) {
				throw FieldErrors.of("driverId", "unknown driver");
			}
			AdminVehicle after = adminView(row);
			audit.record(byStaff(staffId, "VEHICLE_DRIVER_ADDED", vehicleId).before(before.drivers())
				.after(after.drivers())
				.reason(note));
			return after;
		});
	}

	/** Ends another driver's authorisation. The driver who registered the vehicle stays; suspend the vehicle instead. */
	public AdminVehicle removeDriver(UUID vehicleId, UUID driverId, String reason, UUID staffId) {
		String note = requireReason(reason);
		return tx.execute(status -> {
			VehiclesRecord row = vehicles.lock(vehicleId).orElseThrow(() -> new ApiException(ErrorCode.NOT_FOUND));
			if (row.getRegisteredBy().equals(driverId)) {
				throw new ApiException(ErrorCode.INVALID_STATE, "problem.vehicle.registrantLink");
			}
			AdminVehicle before = adminView(row);
			if (!vehicles.revoke(driverId, vehicleId, today())) {
				throw new ApiException(ErrorCode.NOT_FOUND);
			}
			AdminVehicle after = adminView(row);
			audit.record(byStaff(staffId, "VEHICLE_DRIVER_REMOVED", vehicleId).before(before.drivers())
				.after(after.drivers())
				.reason(note));
			return after;
		});
	}

	// ---------------------------------------------------------------------------------------------- rules

	/** Copies the given members into the row, normalised, or fails with every field error at once. */
	private void apply(VehicleInput input, VehiclesRecord row, Instant now) {
		FieldErrors errors = new FieldErrors();
		if (input.categoryCode() != null) {
			if (!vehicles.activeCategory(input.categoryCode())) {
				errors.add("categoryCode", "unknown vehicle category");
			}
			row.setCategoryCode(input.categoryCode());
		}
		if (input.plateCode() != null) {
			row.setPlateCode(PlateNumbers.normalise(input.plateCode()));
			if (!PlateNumbers.validCode(row.getPlateCode())) {
				errors.add("plateCode", "enter the code on the plate, for example 3");
			}
		}
		if (input.plateRegion() != null) {
			row.setPlateRegion(PlateNumbers.normaliseRegion(input.plateRegion()));
			if (!PlateNumbers.validRegion(row.getPlateRegion())) {
				errors.add("plateRegion", "enter the region on the plate, for example AA");
			}
		}
		if (input.plateNumber() != null) {
			row.setPlateNumber(PlateNumbers.normalise(input.plateNumber()));
			if (!PlateNumbers.validNumber(row.getPlateNumber())) {
				errors.add("plateNumber", "enter the number on the plate, for example A12345");
			}
		}
		if (input.modelYear() != null) {
			int newest = Year.now(clock.withZone(ADDIS_ABABA)).getValue() + 1;
			if (input.modelYear() < MIN_MODEL_YEAR || input.modelYear() > newest) {
				errors.add("modelYear", "must be between " + MIN_MODEL_YEAR + " and " + newest);
			}
			else {
				row.setModelYear(input.modelYear().shortValue());
			}
		}
		errors.throwIfAny();
		if (input.make() != null) {
			row.setMake(input.make().strip());
		}
		if (input.model() != null) {
			row.setModel(input.model().strip());
		}
		if (input.colourEn() != null) {
			row.setColourEn(input.colourEn().strip());
		}
		if (input.colourAm() != null) {
			row.setColourAm(input.colourAm().isBlank() ? null : input.colourAm().strip());
		}
		row.setUpdatedAt(now).setDetailsChangedAt(now);
	}

	private void countPlateCheck(UUID driverId) {
		rateLimiter.hit("fleet:plate:" + driverId, properties.plateChecksPerDriver());
	}

	private VehiclesRecord lockIn(UUID vehicleId, Status... allowed) {
		VehiclesRecord row = vehicles.lock(vehicleId).orElseThrow(() -> new ApiException(ErrorCode.NOT_FOUND));
		if (!List.of(allowed).contains(Status.valueOf(row.getStatus()))) {
			throw new ApiException(ErrorCode.INVALID_STATE, "problem.vehicle.statusTransition", row.getStatus());
		}
		return row;
	}

	/** Runs a change that may collide with another live vehicle's plate (unique index, so also under concurrency). */
	private static <T> T plateGuarded(Supplier<ApiException> refusal, Supplier<T> change) {
		try {
			return change.get();
		}
		catch (DuplicateKeyException ex) {
			throw refusal.get();
		}
	}

	/** The same for every duplicate, whoever registered the plate and whatever its status. */
	private static ApiException plateRefused() {
		return FieldErrors.of("plateNumber",
				"this plate cannot be registered; check it, or contact support if you drive this vehicle");
	}

	private static String requireReason(String reason) {
		if (reason == null || reason.isBlank()) {
			throw FieldErrors.of("reason", "must not be blank");
		}
		return reason.strip();
	}

	private LocalDate today() {
		return LocalDate.ofInstant(clock.instant(), ADDIS_ABABA);
	}

	private static AuditEntry byStaff(UUID staffId, String action, UUID vehicleId) {
		return AuditEntry.staff(staffId, action, TARGET, vehicleId.toString());
	}

	private static AuditEntry byDriver(UUID driverId, String action, UUID vehicleId) {
		return new AuditEntry("USER", driverId, null, action, TARGET, vehicleId.toString(), null, null, null);
	}

	// ---------------------------------------------------------------------------------------------- views

	private AdminVehicle adminView(VehiclesRecord row) {
		return adminViews(List.of(row)).getFirst();
	}

	private List<AdminVehicle> adminViews(List<VehiclesRecord> rows) {
		Map<UUID, List<DriverRef>> drivers = vehicles.drivers(rows.stream().map(VehiclesRecord::getId).toList());
		return rows.stream()
			.map(row -> AdminVehicle.of(view(row, null, drivers.getOrDefault(row.getId(), List.of()))))
			.toList();
	}

	private VehicleView view(VehiclesRecord row, Relation relation) {
		return view(row, relation, vehicles.drivers(List.of(row.getId())).getOrDefault(row.getId(), List.of()));
	}

	private static VehicleView view(VehiclesRecord row, Relation relation, List<DriverRef> drivers) {
		Status status = Status.valueOf(row.getStatus());
		return new VehicleView(row.getId(), row.getCategoryCode(), row.getPlateCode(), row.getPlateRegion(),
				row.getPlateNumber(), row.getMake(), row.getModel(), row.getColourEn(), row.getColourAm(),
				row.getModelYear().intValue(), relation, status,
				row.getApprovedPassengerSeats() == null ? null : row.getApprovedPassengerSeats().intValue(),
				status == Status.SUSPENDED ? row.getSuspensionReason() : row.getReviewNote(), drivers,
				row.getCreatedAt(), row.getDetailsChangedAt(), row.getRegisteredBy());
	}

	/** What a driver enters; in a change, {@code null} keeps the value and an empty {@code colourAm} clears it. */
	public record VehicleInput(String categoryCode, String plateCode, String plateRegion, String plateNumber,
			String make, String model, String colourEn, String colourAm, Integer modelYear, Relation relation) {
	}

}
