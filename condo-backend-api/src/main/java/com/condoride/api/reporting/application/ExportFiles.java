package com.condoride.api.reporting.application;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.stream.Collectors;

import com.condoride.api.driver.application.DriverRegister;
import com.condoride.api.fleet.application.Vehicles;
import com.condoride.api.fleet.application.Vehicles.VehicleView;
import com.condoride.api.reporting.application.TripFacts.Fact;
import com.condoride.api.reporting.application.TripFacts.RoutedTrip;
import com.condoride.api.ride.application.RideFigures;
import com.condoride.api.settlement.application.EarningsFigures;

import org.springframework.stereotype.Component;

/**
 * What stands in each file. Never who travelled, and of drivers no phone number: an authority that needs more has to
 * say on what ground, and the file for it is made by hand (product requirements §20.1).
 */
@Component
class ExportFiles {

	private final TripFacts facts;

	private final RideFigures rides;

	private final EarningsFigures earnings;

	private final DriverRegister drivers;

	private final Vehicles vehicles;

	ExportFiles(TripFacts facts, RideFigures rides, EarningsFigures earnings, DriverRegister drivers,
			Vehicles vehicles) {
		this.facts = facts;
		this.rides = rides;
		this.earnings = earnings;
		this.drivers = drivers;
		this.vehicles = vehicles;
	}

	/** The caller finishes or closes it. */
	CsvFile write(ExportKind kind, Instant from, Instant until) {
		return switch (kind) {
			case TRIPS -> trips(from, until);
			case VEHICLES -> vehicles(from, until);
			case DRIVERS -> drivers(from, until);
			case POSITIONS -> positions(from, until);
			case DRIVER_EARNINGS -> earnings(from, until);
		};
	}

	private CsvFile trips(Instant from, Instant until) {
		List<Fact> trips = facts.of(facts.routed(from, until));
		Map<UUID, String> names = names(trips.stream().map(fact -> fact.trip().driverId()).distinct().toList());
		Map<UUID, String> plates = plates(trips.stream().map(fact -> fact.trip().vehicleId()).distinct().toList());
		CsvFile file = new CsvFile("trip_id", "route_code", "route_name", "direction", "driver_name", "vehicle_plate",
				"vehicle_category", "planned_departure", "planned_arrival", "left_at", "ended_at", "status",
				"seats_offered", "passengers", "fares_etb");
		return filled(file, () -> trips.forEach(fact -> {
			var trip = fact.trip();
			file.line(trip.id(), fact.route().code(), fact.route().nameEn(), trip.direction(),
					names.get(trip.driverId()), plates.get(trip.vehicleId()), trip.vehicleCategory(), trip.departureAt(),
					trip.arrivalAt(), trip.startedAt(), trip.endedAt(), trip.status().name(), trip.seatsOffered(),
					fact.booked().passengers(), etb(fact.booked().faresMinor()));
		}));
	}

	private CsvFile vehicles(Instant from, Instant until) {
		Map<UUID, List<RoutedTrip>> trips = held(from, until).stream()
			.collect(Collectors.groupingBy(trip -> trip.trip().vehicleId()));
		List<VehicleView> used = vehicles.all(trips.keySet())
			.stream()
			.sorted(Comparator.comparing(ExportFiles::plate))
			.toList();
		CsvFile file = new CsvFile("plate", "category", "make", "model", "colour", "model_year", "passenger_seats",
				"status", "trips");
		return filled(file,
				() -> used.forEach(vehicle -> file.line(plate(vehicle), vehicle.categoryCode(), vehicle.make(),
						vehicle.model(), vehicle.colourEn(), vehicle.modelYear(), vehicle.approvedPassengerSeats(),
						vehicle.status().name(), trips.get(vehicle.id()).size())));
	}

	private CsvFile drivers(Instant from, Instant until) {
		Map<UUID, List<RoutedTrip>> trips = held(from, until).stream()
			.collect(Collectors.groupingBy(trip -> trip.trip().driverId()));
		Map<UUID, String> plates = plates(trips.values()
			.stream()
			.flatMap(List::stream)
			.map(trip -> trip.trip().vehicleId())
			.distinct()
			.toList());
		List<DriverRegister.Entry> drove = drivers.of(trips.keySet())
			.stream()
			.sorted(Comparator.comparing(DriverRegister.Entry::name, Comparator.nullsLast(Comparator.naturalOrder()))
				.thenComparing(DriverRegister.Entry::id))
			.toList();
		CsvFile file = new CsvFile("driver_id", "driver_name", "operator_type", "licence_grade", "status", "approved_at",
				"vehicle_plates", "trips");
		return filled(file, () -> drove.forEach(driver -> {
			List<RoutedTrip> own = trips.get(driver.id());
			file.line(driver.id(), driver.name(), driver.operatorType(), driver.licenceGrade(), driver.status(),
					driver.approvedAt(),
					own.stream()
						.map(trip -> plates.get(trip.trip().vehicleId()))
						.distinct()
						.sorted()
						.collect(Collectors.joining("; ")),
					own.size());
		}));
	}

	private CsvFile positions(Instant from, Instant until) {
		List<RoutedTrip> trips = held(from, until);
		Map<UUID, String> plates = plates(trips.stream().map(trip -> trip.trip().vehicleId()).distinct().toList());
		Map<UUID, String> plateOf = trips.stream()
			.collect(Collectors.toMap(trip -> trip.trip().id(), trip -> plates.get(trip.trip().vehicleId())));
		CsvFile file = new CsvFile("trip_id", "vehicle_plate", "recorded_at", "latitude", "longitude", "speed_kmh",
				"accuracy_m");
		return filled(file,
				() -> rides.trail(trips.stream().map(trip -> trip.trip().id()).toList(),
						at -> file.line(at.rideId(), plateOf.get(at.rideId()), at.at(), at.lat(), at.lng(),
								at.speedMps() == null ? null : Math.round(at.speedMps() * 3.6),
								at.accuracyM() == null ? null : Math.round(at.accuracyM()))));
	}

	private CsvFile earnings(Instant from, Instant until) {
		List<EarningsFigures.DriverTotal> totals = earnings.byDriver(from, until);
		Map<UUID, String> names = names(totals.stream().map(EarningsFigures.DriverTotal::driverId).toList());
		CsvFile file = new CsvFile("driver_id", "driver_name", "trips", "passengers", "fares_in_cash_etb",
				"fares_paid_online_etb", "block_pickups_etb", "commission_etb", "net_earnings_etb");
		return filled(file, () -> totals.forEach(total -> file.line(total.driverId(), names.get(total.driverId()),
				total.trips(), total.passengers(), etb(total.earned().cashFaresMinor()),
				etb(total.earned().digitalFaresMinor()), etb(total.earned().pickupSurchargesMinor()), etb(total.earned().commissionMinor()),
				etb(total.earned().netMinor()))));
	}

	private static CsvFile filled(CsvFile file, Runnable lines) {
		try {
			lines.run();
			return file;
		}
		catch (RuntimeException ex) {
			file.close();
			throw ex;
		}
	}

	private List<RoutedTrip> held(Instant from, Instant until) {
		return facts.routed(from, until).stream().filter(trip -> !trip.trip().calledOff()).toList();
	}

	private Map<UUID, String> names(List<UUID> driverIds) {
		Map<UUID, String> names = new HashMap<>();
		drivers.of(driverIds).forEach(driver -> names.put(driver.id(), driver.name()));
		return names;
	}

	private Map<UUID, String> plates(List<UUID> vehicleIds) {
		return vehicles.plates(vehicleIds);
	}

	private static String plate(VehicleView vehicle) {
		return vehicle.plateCode() + " " + vehicle.plateRegion() + " " + vehicle.plateNumber();
	}

	private static BigDecimal etb(long santim) {
		return BigDecimal.valueOf(santim, 2);
	}

}
