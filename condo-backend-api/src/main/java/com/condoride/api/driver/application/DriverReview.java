package com.condoride.api.driver.application;

import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.time.format.DateTimeParseException;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;
import java.util.stream.Stream;

import com.condoride.api.admin.application.AuditTrail;
import com.condoride.api.driver.application.Checklists.Checklist;
import com.condoride.api.driver.application.Checklists.Slot;
import com.condoride.api.driver.application.Checklists.VehicleDocuments;
import com.condoride.api.driver.application.DriverViews.DriverDetail;
import com.condoride.api.driver.application.DriverViews.QueueItem;
import com.condoride.api.driver.application.DriverViews.QueueVehicle;
import com.condoride.api.driver.application.DriverViews.ReviewChecklistItem;
import com.condoride.api.driver.application.DriverViews.ReviewDocument;
import com.condoride.api.driver.application.DriverViews.StatusChange;
import com.condoride.api.driver.domain.DriverProfile;
import com.condoride.api.driver.domain.DriverStatus;
import com.condoride.api.driver.domain.VerificationDocument;
import com.condoride.api.driver.infrastructure.DriverProfileStore;
import com.condoride.api.driver.infrastructure.DriverProfileStore.Position;
import com.condoride.api.driver.infrastructure.StatusHistoryStore;
import com.condoride.api.fleet.application.VehicleDetails.AdminVehicle;
import com.condoride.api.fleet.application.Vehicles;
import com.condoride.api.fleet.application.Vehicles.Status;
import com.condoride.api.identity.application.AccountDirectory;
import com.condoride.api.identity.application.AccountDirectory.Contact;
import com.condoride.api.platform.crypto.FieldCipher;
import com.condoride.api.platform.web.paging.CursorPage;
import com.condoride.api.platform.web.paging.Cursors;
import com.condoride.api.platform.web.problem.ApiException;
import com.condoride.api.platform.web.problem.ErrorCode;

import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionTemplate;

/** The officers' side of driver verification: the queue, one application, and the status decisions (§2.9.2). */
@Service
public class DriverReview {

	private final DriverProfileStore profiles;

	private final Vehicles vehicles;

	private final StatusHistoryStore history;

	private final Checklists checklists;

	private final DriverStatusChanges statusChanges;

	private final AccountDirectory accounts;

	private final FieldCipher cipher;

	private final AuditTrail audit;

	private final TransactionTemplate tx;

	DriverReview(DriverProfileStore profiles, Vehicles vehicles, StatusHistoryStore history,
			Checklists checklists, DriverStatusChanges statusChanges, AccountDirectory accounts, FieldCipher cipher,
			AuditTrail audit, TransactionTemplate tx) {
		this.profiles = profiles;
		this.vehicles = vehicles;
		this.history = history;
		this.checklists = checklists;
		this.statusChanges = statusChanges;
		this.accounts = accounts;
		this.cipher = cipher;
		this.audit = audit;
		this.tx = tx;
	}

	/** @param query part of a name, or a whole phone number */
	public CursorPage<QueueItem> list(DriverStatus status, String query, String cursor, Integer requestedLimit) {
		int limit = Cursors.limit(requestedLimit);
		String name = query == null || query.isBlank() ? null : query.strip();
		UUID byPhone = name == null ? null : accounts.findByPhone(name).orElse(null);
		List<DriverProfile> rows = profiles.search(status, name, byPhone, position(cursor), limit + 1);
		List<DriverProfile> page = rows.subList(0, Math.min(limit, rows.size()));
		Map<UUID, Contact> contacts = accounts.contacts(page.stream().map(DriverProfile::userId).toList());
		List<QueueItem> items = page.stream().map(row -> queueItem(row, contacts.get(row.userId()))).toList();
		if (rows.size() <= limit) {
			return CursorPage.last(items);
		}
		Position last = Position.of(page.getLast());
		return new CursorPage<>(items, Cursors.encode(last.submittedAt().toString(), last.userId().toString()));
	}

	public Map<DriverStatus, Integer> counts() {
		return profiles.counts();
	}

	/** Shows document numbers, so every read is audited. */
	public DriverDetail detail(Actor actor, UUID driverId) {
		return tx.execute(status -> {
			DriverProfile profile = profiles.find(driverId).orElseThrow(() -> new ApiException(ErrorCode.NOT_FOUND));
			audit.record(actor.entry("DRIVER_VIEWED", "DRIVER", driverId));
			return detail(profile);
		});
	}

	public DriverDetail startReview(Actor actor, UUID driverId) {
		return decide(actor, driverId, "DRIVER_REVIEW_STARTED", DriverStatus.SUBMITTED, DriverStatus.UNDER_REVIEW, null);
	}

	public DriverDetail requestChanges(Actor actor, UUID driverId, String note) {
		return decide(actor, driverId, "DRIVER_CHANGES_REQUESTED", DriverStatus.UNDER_REVIEW,
				DriverStatus.CHANGES_REQUESTED, note);
	}

	public DriverDetail approve(Actor actor, UUID driverId) {
		return decide(actor, driverId, "DRIVER_APPROVED", DriverStatus.UNDER_REVIEW, DriverStatus.APPROVED, null);
	}

	public DriverDetail reject(Actor actor, UUID driverId, String reason) {
		return decide(actor, driverId, "DRIVER_REJECTED", DriverStatus.UNDER_REVIEW, DriverStatus.REJECTED, reason);
	}

	public DriverDetail suspend(Actor actor, UUID driverId, String reason) {
		return decide(actor, driverId, "DRIVER_SUSPENDED", DriverStatus.APPROVED, DriverStatus.SUSPENDED, reason);
	}

	/** Needs the same documents and vehicle as an approval, or the driver would be suspended again the next day. */
	public DriverDetail reinstate(Actor actor, UUID driverId) {
		return decide(actor, driverId, "DRIVER_REINSTATED", DriverStatus.SUSPENDED, DriverStatus.APPROVED, null);
	}

	private DriverDetail decide(Actor actor, UUID driverId, String action, DriverStatus from, DriverStatus to,
			String reason) {
		return tx.execute(status -> {
			DriverProfile before = profiles.lock(driverId).orElseThrow(() -> new ApiException(ErrorCode.NOT_FOUND));
			if (before.status() != from) {
				throw DriverStatusChanges.notAllowed(before, to);
			}
			if (to == DriverStatus.APPROVED) {
				requireNoBlockers(before);
				accounts.grantDriverRole(driverId);
			}
			DriverProfile after = statusChanges.move(before, to, reason, actor);
			audit.record(actor.entry(action, "DRIVER", driverId)
				.before(Map.of("status", before.status()))
				.after(Map.of("status", after.status()))
				.reason(reason));
			return detail(after);
		});
	}

	private void requireNoBlockers(DriverProfile profile) {
		// Someone may be changing these vehicles or their documents: wait for them, always in the same order.
		checklists.of(profile)
			.vehicles()
			.stream()
			.map(vehicle -> vehicle.vehicle().id())
			.sorted()
			.forEach(vehicles::lock);
		List<String> blockers = checklists.approvalBlockers(checklists.of(profile));
		if (!blockers.isEmpty()) {
			throw blocked("problem.driver.approvalBlocked", blockers);
		}
	}

	static ApiException blocked(String detailKey, List<String> blockers) {
		return new ApiException(ErrorCode.INVALID_STATE, detailKey, new Object[] { String.join(" ", blockers) },
				Map.of("blockers", blockers));
	}

	private QueueItem queueItem(DriverProfile profile, Contact contact) {
		Checklist checklist = checklists.of(profile);
		List<Slot> required = checklist.allSlots().stream().filter(Slot::required).toList();
		QueueVehicle vehicle = checklist.vehicles()
			.stream()
			.map(VehicleDocuments::vehicle)
			.filter(candidate -> candidate.status() != Status.REJECTED)
			.findFirst()
			.map(shown -> new QueueVehicle(Checklists.plate(shown), shown.categoryCode()))
			.orElse(null);
		return new QueueItem(profile.userId(), name(profile, contact), contact.phoneMasked(), profile.operatorType(),
				profile.status(), profile.submittedAt(), (int) required.stream().filter(Slot::inForce).count(),
				required.size(), vehicle);
	}

	private DriverDetail detail(DriverProfile profile) {
		Checklist checklist = checklists.of(profile);
		Contact contact = accounts.contacts(List.of(profile.userId())).get(profile.userId());
		List<StatusHistoryStore.Entry> changes = history.of(profile.userId());
		Set<UUID> staffIds = Stream
			.concat(changes.stream().filter(change -> change.actorType().equals("STAFF")).map(change -> change.actorId()),
					checklist.allSlots().stream().map(Slot::current).filter(Objects::nonNull).map(d -> d.reviewedBy()))
			.filter(Objects::nonNull)
			.collect(Collectors.toSet());
		Map<UUID, String> staffNames = accounts.staffNames(staffIds);
		String name = name(profile, contact);
		List<String> blockers = checklists.approvalBlockers(checklist);
		return new DriverDetail(profile.userId(), name, contact.phoneMasked(), profile.operatorType(), profile.status(),
				profile.licenceGrade(), profile.reviewNote(), profile.suspensionReason(), profile.submittedAt(),
				profile.approvedAt(), profile.status() == DriverStatus.UNDER_REVIEW && blockers.isEmpty(), blockers,
				checklist.allSlots()
					.stream()
					.map(slot -> new ReviewChecklistItem(slot.type(), slot.type().ownerType(), slot.vehicleId(),
							slot.required(), slot.current() == null ? null : document(slot.current(), checklist, staffNames)))
					.toList(),
				checklist.vehicles().stream().map(VehicleDocuments::vehicle).map(AdminVehicle::of).toList(),
				changes.stream()
					.map(change -> new StatusChange(change.from(), change.to(), change.reason(), change.actorType(),
							switch (change.actorType()) {
								case "STAFF" -> staffNames.get(change.actorId());
								case "USER" -> name;
								default -> null;
							}, change.at()))
					.toList());
	}

	private ReviewDocument document(VerificationDocument document, Checklist checklist, Map<UUID, String> staffNames) {
		String number = document.numberEnc() == null ? null : new String(
				cipher.decrypt(document.numberEnc(), DriverDocuments.numberContext(document.id())), StandardCharsets.UTF_8);
		return new ReviewDocument(document.id(), document.statusOn(checklist.today()), document.expiresOn(),
				document.rejectionReason(), document.submittedAt(), number, document.contentType(),
				document.reviewedAt(), document.reviewedBy() == null ? null : staffNames.get(document.reviewedBy()));
	}

	/** Drivers without a name yet are shown by their masked number. */
	private static String name(DriverProfile profile, Contact contact) {
		return profile.fullName() == null ? contact.phoneMasked() : profile.fullName();
	}

	private static Position position(String cursor) {
		if (cursor == null || cursor.isBlank()) {
			return null;
		}
		List<String> parts = Cursors.decode(cursor, 2);
		try {
			return new Position(Instant.parse(parts.get(0)), UUID.fromString(parts.get(1)));
		}
		catch (DateTimeParseException | IllegalArgumentException ex) {
			throw new ApiException(ErrorCode.VALIDATION_FAILED, "problem.cursor.invalid");
		}
	}

}
