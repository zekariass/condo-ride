package com.condoride.api.driver.application;

import java.time.Clock;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Comparator;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.function.Function;
import java.util.stream.Collectors;

import com.condoride.api.driver.application.DriverProperties.OperatorTypeSettings;
import com.condoride.api.driver.domain.DocumentStatus;
import com.condoride.api.driver.domain.DocumentType;
import com.condoride.api.driver.domain.DriverProfile;
import com.condoride.api.driver.domain.OwnerType;
import com.condoride.api.driver.domain.VerificationDocument;
import com.condoride.api.driver.infrastructure.DocumentStore;
import com.condoride.api.fleet.application.Vehicles;
import com.condoride.api.fleet.application.Vehicles.Relation;
import com.condoride.api.fleet.application.Vehicles.Status;
import com.condoride.api.fleet.application.Vehicles.VehicleView;
import com.condoride.api.platform.time.TimeConfig;

import org.springframework.context.MessageSource;
import org.springframework.context.i18n.LocaleContextHolder;
import org.springframework.stereotype.Component;

/**
 * Which documents a driver and their vehicles need, and how they stand today. The one place that decides what is
 * missing, what blocks an approval and whether a vehicle may be driven.
 */
@Component
class Checklists {

	private final OperatorTypes operatorTypes;

	private final DocumentStore documents;

	private final Vehicles vehicles;

	private final MessageSource messages;

	private final Clock clock;

	Checklists(OperatorTypes operatorTypes, DocumentStore documents, Vehicles vehicles, MessageSource messages,
			Clock clock) {
		this.operatorTypes = operatorTypes;
		this.documents = documents;
		this.vehicles = vehicles;
		this.messages = messages;
		this.clock = clock;
	}

	/** Expiry dates are calendar days in Addis Ababa. */
	LocalDate today() {
		return LocalDate.now(clock.withZone(TimeConfig.ADDIS_ABABA));
	}

	Checklist of(DriverProfile profile) {
		return of(profile, today());
	}

	/** As it will stand on {@code day}, going by the documents approved so far. */
	Checklist of(DriverProfile profile, LocalDate day) {
		return of(papers(List.of(profile)).get(profile.userId()), day);
	}

	/** What the checklists of these drivers are made of, by driver id, with the same few queries however many there are. */
	Map<UUID, Papers> papers(Collection<DriverProfile> profiles) {
		List<UUID> driverIds = profiles.stream().map(DriverProfile::userId).toList();
		Map<UUID, List<VehicleView>> byDriver = vehicles.ofDrivers(driverIds);
		List<VerificationDocument> stored = documents.current(driverIds,
				byDriver.values().stream().flatMap(List::stream).map(VehicleView::id).distinct().toList());
		Map<UUID, List<VerificationDocument>> byOwner = stored.stream()
			.collect(Collectors.groupingBy(VerificationDocument::ownerId));
		return profiles.stream().collect(Collectors.toMap(DriverProfile::userId, profile -> {
			List<VehicleView> own = byDriver.getOrDefault(profile.userId(), List.of())
				.stream()
				.filter(vehicle -> vehicle.status() != Status.RETIRED)
				.toList();
			return new Papers(profile, own,
					byOwner.getOrDefault(profile.userId(), List.of())
						.stream()
						.filter(document -> document.ownerType() == OwnerType.DRIVER)
						.toList(),
					own.stream()
						.map(VehicleView::id)
						.collect(Collectors.toMap(Function.identity(), id -> byOwner.getOrDefault(id, List.of()))));
		}));
	}

	/** As it will stand on {@code day}, going by the documents approved so far. */
	Checklist of(Papers papers, LocalDate day) {
		DriverProfile profile = papers.profile();
		OperatorTypeSettings type = operatorTypes.get(profile.operatorType());
		List<Slot> driverSlots = slots(type, OwnerType.DRIVER, null, null, papers.own(), day);
		List<VehicleDocuments> vehicleDocuments = papers.vehicles()
			.stream()
			.map(vehicle -> ofVehicle(profile, vehicle, vehicle.relation(), papers.ofVehicles().get(vehicle.id()), day))
			.toList();
		return new Checklist(profile, driverSlots, vehicleDocuments, day);
	}

	/** A vehicle seen by an officer: what it needs for one of its drivers. */
	VehicleDocuments ofVehicle(DriverProfile driver, VehicleView vehicle, Relation relation) {
		return ofVehicle(driver, vehicle, relation, documents.currentOfVehicle(vehicle.id()), today());
	}

	private VehicleDocuments ofVehicle(DriverProfile driver, VehicleView vehicle, Relation relation,
			List<VerificationDocument> stored, LocalDate today) {
		OperatorTypeSettings type = operatorTypes.get(driver.operatorType());
		// Reviewed against details that have changed since: must be reviewed again. Only the driver's own authorisation counts.
		List<VerificationDocument> relevant = stored.stream()
			.filter(document -> vehicle.id().equals(document.vehicleId()))
			.filter(document -> !document.type().personal() || document.uploadedBy().equals(driver.userId()))
			.map(document -> document.reopenedIfReviewedBefore(vehicle.detailsChangedAt()))
			.toList();
		return new VehicleDocuments(vehicle, type.vehicleCategories().contains(vehicle.categoryCode()),
				slots(type, OwnerType.VEHICLE, vehicle.id(), relation, relevant, today));
	}

	private static List<Slot> slots(OperatorTypeSettings type, OwnerType ownerType, UUID vehicleId, Relation relation,
			List<VerificationDocument> stored, LocalDate today) {
		List<Slot> slots = new ArrayList<>();
		for (DocumentType documentType : DocumentType.values()) {
			if (documentType.ownerType() != ownerType) {
				continue;
			}
			List<VerificationDocument> candidates = stored.stream()
				.filter(document -> document.type() == documentType)
				.toList();
			boolean required = type.requiredDocuments().contains(documentType)
					&& (documentType != DocumentType.OWNER_AUTHORISATION || relation != Relation.OWNER);
			if (!required && candidates.isEmpty()) {
				continue;
			}
			// The latest submission counts; an upload that has not arrived yet shows only when there is nothing else.
			VerificationDocument current = candidates.stream()
				.max(Comparator
					.comparing(VerificationDocument::submittedAt, Comparator.nullsFirst(Comparator.naturalOrder()))
					.thenComparing(VerificationDocument::createdAt))
				.orElse(null);
			boolean inForce = candidates.stream().anyMatch(document -> document.inForce(today));
			boolean expired = !inForce && candidates.stream()
				.anyMatch(document -> document.statusOn(today) == DocumentStatus.EXPIRED);
			slots.add(new Slot(documentType, vehicleId, required, current, inForce, expired));
		}
		return slots;
	}

	/** The vehicle's own papers come from whoever registered it; a second driver brings only their authorisation. */
	static boolean suppliedBy(UUID driverId, DocumentType type, VehicleView vehicle) {
		return type.personal() || driverId.equals(vehicle.registeredBy());
	}

	/** One sentence per document that is not approved and valid. */
	List<String> blockers(List<Slot> slots, VehicleView vehicle, LocalDate today) {
		List<String> blockers = new ArrayList<>();
		for (Slot slot : slots) {
			if (!slot.required()) {
				continue;
			}
			String problem = problem(slot.current(), today);
			if (problem != null) {
				String label = text("driver.document." + slot.type());
				blockers.add(vehicle == null ? text("driver.blocker." + problem, label)
						: text("driver.blocker.vehicleDocument", plate(vehicle), text("driver.blocker." + problem, label)));
			}
		}
		return blockers;
	}

	private static String problem(VerificationDocument document, LocalDate today) {
		if (document == null) {
			return "missing";
		}
		return switch (document.statusOn(today)) {
			case AWAITING_UPLOAD, SUPERSEDED -> "missing";
			case PENDING -> "pending";
			case REJECTED -> "rejected";
			case EXPIRED -> "expired";
			case APPROVED -> null;
		};
	}

	/** Why the driver cannot be approved or reinstated now. */
	List<String> approvalBlockers(Checklist checklist) {
		List<String> blockers = new ArrayList<>(blockers(checklist.driverSlots(), null, checklist.today()));
		if (checklist.vehicles().stream().noneMatch(VehicleDocuments::usable)) {
			blockers.add(text("driver.blocker.noVehicle"));
			checklist.vehicles()
				.stream()
				.filter(vehicle -> vehicle.vehicle().status() == Status.APPROVED
						|| vehicle.vehicle().status() == Status.PENDING)
				.forEach(vehicle -> blockers
					.addAll(blockers(vehicle.slots(), vehicle.vehicle(), checklist.today())));
		}
		return blockers;
	}

	String text(String key, Object... args) {
		return messages.getMessage(key, args, LocaleContextHolder.getLocale());
	}

	static String plate(VehicleView vehicle) {
		return vehicle.plateCode() + " " + vehicle.plateRegion() + " " + vehicle.plateNumber();
	}

	/**
	 * @param vehicles the driver's vehicles that are not retired
	 * @param own the driver's own documents
	 * @param ofVehicles every document of each vehicle, by vehicle id
	 */
	record Papers(DriverProfile profile, List<VehicleView> vehicles, List<VerificationDocument> own,
			Map<UUID, List<VerificationDocument>> ofVehicles) {
	}

	/**
	 * One line of the checklist.
	 *
	 * @param current the document to show and review: the latest submission
	 * @param inForce an approved, valid document exists; it may be older than {@code current} during a renewal
	 * @param expired there was one, and it has expired
	 */
	record Slot(DocumentType type, UUID vehicleId, boolean required, VerificationDocument current, boolean inForce,
			boolean expired) {
	}

	/** @param allowed the operator type may use this vehicle category */
	record VehicleDocuments(VehicleView vehicle, boolean allowed, List<Slot> slots) {

		boolean documentsInForce() {
			return slots.stream().allMatch(slot -> !slot.required() || slot.inForce());
		}

		boolean usable() {
			return allowed && vehicle.status() == Status.APPROVED && documentsInForce();
		}

		/** What this driver has to bring; the rest is for whoever registered the vehicle. */
		List<Slot> suppliedBy(UUID driverId) {
			return slots.stream().filter(slot -> Checklists.suppliedBy(driverId, slot.type(), vehicle)).toList();
		}

	}

	private static boolean isMissing(Slot slot, LocalDate today) {
		return slot.required() && (slot.current() == null || !slot.current().presentable(today));
	}

	record Checklist(DriverProfile profile, List<Slot> driverSlots, List<VehicleDocuments> vehicles, LocalDate today) {

		List<Slot> allSlots() {
			List<Slot> all = new ArrayList<>(driverSlots);
			vehicles.forEach(vehicle -> all.addAll(vehicle.slots()));
			return all;
		}

		/** What the driver sees: only documents they supply themselves. */
		List<Slot> ownSlots() {
			List<Slot> own = new ArrayList<>(driverSlots);
			vehicles.forEach(vehicle -> own.addAll(vehicle.suppliedBy(profile.userId())));
			return own;
		}

		boolean mayPublish() {
			return driverSlots.stream().allMatch(slot -> !slot.required() || slot.inForce())
					&& vehicles.stream().anyMatch(VehicleDocuments::usable);
		}

		/** What the application still needs; one vehicle with the documents this driver supplies is enough. */
		List<String> missing() {
			Set<String> missing = new LinkedHashSet<>();
			if (profile.firstName() == null) {
				missing.add("firstName");
			}
			if (profile.lastName() == null) {
				missing.add("lastName");
			}
			if (profile.licenceGrade() == null) {
				missing.add("licenceGrade");
			}
			driverSlots.stream().filter(slot -> isMissing(slot, today)).forEach(slot -> missing.add(slot.type().name()));
			List<Slot> bestVehicle = vehicles.stream()
				.filter(vehicle -> vehicle.allowed() && (vehicle.vehicle().status() == Status.PENDING
						|| vehicle.vehicle().status() == Status.APPROVED))
				.map(vehicle -> vehicle.suppliedBy(profile.userId())
					.stream()
					.filter(slot -> isMissing(slot, today))
					.toList())
				.min(Comparator.comparingInt(List::size))
				.orElse(null);
			if (bestVehicle == null) {
				missing.add("vehicle");
			}
			else {
				bestVehicle.forEach(slot -> missing.add(slot.type().name()));
			}
			return List.copyOf(missing);
		}

		/** Required documents whose expiry leaves the driver unable to publish; empty when something else is the cause. */
		List<DocumentType> suspendingExpiries() {
			Set<DocumentType> expired = new LinkedHashSet<>();
			driverSlots.stream().filter(slot -> slot.required() && slot.expired()).forEach(slot -> expired.add(slot.type()));
			if (vehicles.stream().noneMatch(VehicleDocuments::usable)) {
				vehicles.stream()
					.filter(vehicle -> vehicle.allowed() && vehicle.vehicle().status() == Status.APPROVED)
					.flatMap(vehicle -> vehicle.slots().stream())
					.filter(slot -> slot.required() && slot.expired())
					.forEach(slot -> expired.add(slot.type()));
			}
			return List.copyOf(expired);
		}

	}

}
