package com.condoride.api.safety.application;

import java.time.Clock;
import java.time.Instant;
import java.time.format.DateTimeParseException;
import java.time.temporal.ChronoUnit;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;

import com.condoride.api.admin.application.AuditEntry;
import com.condoride.api.admin.application.AuditTrail;
import com.condoride.api.booking.application.FollowedTrips;
import com.condoride.api.booking.application.FollowedTrips.Trip;
import com.condoride.api.geo.application.LatLng;
import com.condoride.api.geo.application.PlaceService;
import com.condoride.api.identity.application.AccountDirectory;
import com.condoride.api.identity.application.AccountDirectory.Reachable;
import com.condoride.api.passenger.application.TrustedContacts;
import com.condoride.api.platform.logging.Redact;
import com.condoride.api.platform.web.paging.CursorPage;
import com.condoride.api.platform.web.paging.Cursors;
import com.condoride.api.platform.web.problem.ApiException;
import com.condoride.api.platform.web.problem.ErrorCode;
import com.condoride.api.ride.application.LiveRides;
import com.condoride.api.ride.application.LiveViews.AdminRide;
import com.condoride.api.ride.application.LiveViews.LivePosition;
import com.condoride.api.ride.application.RideRuns;
import com.condoride.api.ride.application.RideRuns.Progress;
import com.condoride.api.safety.application.DeskViews.Closing;
import com.condoride.api.safety.application.DeskViews.Contacts;
import com.condoride.api.safety.application.DeskViews.Detail;
import com.condoride.api.safety.application.DeskViews.Entry;
import com.condoride.api.safety.application.DeskViews.IncidentText;
import com.condoride.api.safety.application.DeskViews.IncidentTrip;
import com.condoride.api.safety.application.DeskViews.Item;
import com.condoride.api.safety.application.DeskViews.Kind;
import com.condoride.api.safety.application.DeskViews.Outcome;
import com.condoride.api.safety.application.DeskViews.Person;
import com.condoride.api.safety.application.DeskViews.PhoneLocation;
import com.condoride.api.safety.application.DeskViews.Role;
import com.condoride.api.safety.application.DeskViews.Summary;
import com.condoride.api.safety.application.SosTypes.Status;
import com.condoride.api.safety.application.SosTypes.TextStatus;
import com.condoride.api.safety.infrastructure.IncidentStore;
import com.condoride.api.safety.infrastructure.IncidentStore.Counts;
import com.condoride.api.safety.infrastructure.IncidentStore.Position;
import com.condoride.jooq.safety.tables.records.IncidentsRecord;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** Staff who help: they see every call at once, take it, write down what they did and close it (technical design §15.1). */
@Service
public class SafetyDesk {

	private static final String STAFF = "STAFF";

	private static final String TARGET = "INCIDENT";

	private final IncidentStore incidents;

	private final ShareLinks links;

	private final LiveRides rides;

	private final RideRuns runs;

	private final FollowedTrips trips;

	private final PlaceService places;

	private final TrustedContacts trustedContacts;

	private final AccountDirectory accounts;

	private final AuditTrail audit;

	private final Clock clock;

	SafetyDesk(IncidentStore incidents, ShareLinks links, LiveRides rides, RideRuns runs, FollowedTrips trips,
			PlaceService places, TrustedContacts trustedContacts, AccountDirectory accounts, AuditTrail audit,
			Clock clock) {
		this.incidents = incidents;
		this.links = links;
		this.rides = rides;
		this.runs = runs;
		this.trips = trips;
		this.places = places;
		this.trustedContacts = trustedContacts;
		this.accounts = accounts;
		this.audit = audit;
		this.clock = clock;
	}

	/** For the banner that every page of the console shows. */
	public Summary summary() {
		Counts counts = incidents.counts();
		return new Summary(counts.open(), counts.inProgress(), counts.oldestOpenAt());
	}

	/** Newest first. */
	public CursorPage<Item> list(boolean closed, String cursor, Integer limit) {
		int size = Cursors.limit(limit);
		Set<Status> statuses = closed ? Set.of(Status.CLOSED) : Set.of(Status.OPEN, Status.IN_PROGRESS);
		List<IncidentsRecord> rows = incidents.page(statuses, position(cursor), size + 1);
		if (rows.size() <= size) {
			return CursorPage.last(items(rows));
		}
		List<IncidentsRecord> page = rows.subList(0, size);
		IncidentsRecord last = page.getLast();
		return new CursorPage<>(items(page),
				Cursors.encode(last.getCreatedAt().toString(), last.getId().toString()));
	}

	public Detail get(UUID id) {
		return detail(find(id));
	}

	@Transactional
	public Contacts contacts(UUID staffId, UUID id) {
		IncidentsRecord incident = find(id);
		UUID driverId = ride(incident).driver().id();
		Map<UUID, Reachable> people = accounts.reachable(Set.of(incident.getReporterUserId(), driverId));
		audit.record(AuditEntry.staff(staffId, "INCIDENT_CONTACTS_VIEWED", TARGET, id.toString()));
		return new Contacts(person(people.get(incident.getReporterUserId())), person(people.get(driverId)),
				trustedContacts.of(incident.getReporterUserId())
					.stream()
					.map(contact -> new Person(contact.name(), contact.phone()))
					.toList());
	}

	/** Also from a colleague who has it. */
	@Transactional
	public Detail take(UUID staffId, UUID id) {
		IncidentsRecord incident = lockOpen(id);
		if (!staffId.equals(incident.getHandledBy())) {
			Instant now = now();
			incidents.take(id, staffId, now);
			incidents.insertEntry(id, "TAKEN", STAFF, staffId, null, now);
			audit.record(AuditEntry.staff(staffId, "INCIDENT_TAKEN", TARGET, id.toString())
				.before(incident.getHandledBy() == null ? null : Map.of("handledBy", incident.getHandledBy())));
		}
		return detail(find(id));
	}

	/** Also after closing. */
	@Transactional
	public Detail note(UUID staffId, UUID id, String note) {
		find(id);
		incidents.insertEntry(id, "NOTE", STAFF, staffId, note.strip(), now());
		// What it says may be about people: it stays with the incident.
		audit.record(AuditEntry.staff(staffId, "INCIDENT_NOTE_ADDED", TARGET, id.toString()));
		return detail(find(id));
	}

	/** Ends the links that trusted contacts got. Somebody has to have taken it, so that nobody closes what nobody saw. */
	@Transactional
	public Detail close(UUID staffId, UUID id, Closing closing) {
		IncidentsRecord incident = lockOpen(id);
		if (incident.getTakenAt() == null) {
			throw new ApiException(ErrorCode.INVALID_STATE, "problem.incident.notTaken");
		}
		Instant now = now();
		incidents.close(id, staffId, closing.outcome().name(), now);
		incidents.insertEntry(id, "CLOSED", STAFF, staffId, closing.note().strip(), now);
		links.endOf(id);
		audit.record(AuditEntry.staff(staffId, "INCIDENT_CLOSED", TARGET, id.toString())
			.after(Map.of("outcome", closing.outcome())));
		return detail(find(id));
	}

	// ------------------------------------------------------------------------------------------------ helpers

	private IncidentsRecord find(UUID id) {
		return incidents.find(id).orElseThrow(() -> new ApiException(ErrorCode.NOT_FOUND));
	}

	private IncidentsRecord lockOpen(UUID id) {
		IncidentsRecord incident = incidents.lock(id).orElseThrow(() -> new ApiException(ErrorCode.NOT_FOUND));
		if (Status.CLOSED.name().equals(incident.getStatus())) {
			throw new ApiException(ErrorCode.INVALID_STATE, "problem.incident.closed");
		}
		return incident;
	}

	private AdminRide ride(IncidentsRecord incident) {
		return rides.findAll(Set.of(incident.getRideId())).get(incident.getRideId());
	}

	/** Same order. */
	private List<Item> items(List<IncidentsRecord> rows) {
		Map<UUID, AdminRide> byRide = rides
			.findAll(rows.stream().map(IncidentsRecord::getRideId).collect(Collectors.toSet()));
		Map<UUID, Reachable> reporters = accounts
			.reachable(rows.stream().map(IncidentsRecord::getReporterUserId).collect(Collectors.toSet()));
		Map<UUID, String> staff = accounts.staffNames(rows.stream()
			.map(IncidentsRecord::getHandledBy)
			.filter(id -> id != null)
			.collect(Collectors.toSet()));
		return rows.stream()
			.map(row -> new Item(row.getId(), Kind.valueOf(row.getKind()), Status.valueOf(row.getStatus()),
					Role.valueOf(row.getReporterRole()), reporters.get(row.getReporterUserId()).fullName(),
					byRide.get(row.getRideId()), row.getCreatedAt(), row.getSafeAt(),
					row.getHandledBy() == null ? null : staff.get(row.getHandledBy()), row.getTakenAt(),
					row.getOutcome() == null ? null : Outcome.valueOf(row.getOutcome()), row.getClosedAt()))
			.toList();
	}

	private Detail detail(IncidentsRecord incident) {
		Item item = items(List.of(incident)).getFirst();
		Reachable reporter = accounts.reachable(Set.of(incident.getReporterUserId())).get(incident.getReporterUserId());
		Progress progress = runs.progress(List.of(incident.getRideId())).get(incident.getRideId());
		List<IncidentText> texts = incidents.texts(incident.getId())
			.stream()
			.map(text -> new IncidentText(text.getType(), text.getContactName(), TextStatus.valueOf(text.getStatus()),
					text.getSentAt()))
			.toList();
		return new Detail(item, Redact.phone(reporter.phoneE164()), incident.getLocation() == null ? null
				: new PhoneLocation(LatLng.of(incident.getLocation()),
						incident.getLocationAccuracyM() == null ? null : incident.getLocationAccuracyM().doubleValue(),
						incident.getLocationAt()),
				progress == null ? null : LivePosition.of(progress.position()),
				incident.getBookingId() == null ? null : trip(trips.find(incident.getBookingId()).orElseThrow()), texts,
				entries(incident, item.reporterName()), clock.instant());
	}

	private IncidentTrip trip(Trip trip) {
		Map<UUID, String> names = places.namesEn(Set.of(trip.pickupPlaceId(), trip.dropoffPlaceId()));
		return new IncidentTrip(trip.bookingId(), trip.code(), trip.status(), trip.seats(), names.get(trip.pickupPlaceId()),
				names.get(trip.dropoffPlaceId()), trip.pickupAt(), trip.dropoffAt());
	}

	private List<Entry> entries(IncidentsRecord incident, String reporterName) {
		var rows = incidents.entries(incident.getId());
		Set<UUID> staffIds = new HashSet<>();
		rows.stream().filter(row -> STAFF.equals(row.getActorType())).forEach(row -> staffIds.add(row.getActorId()));
		Map<UUID, String> staff = accounts.staffNames(staffIds);
		return rows.stream().map(row -> {
			boolean byStaff = STAFF.equals(row.getActorType());
			return new Entry(row.getId(), row.getType(), byStaff, byStaff ? staff.get(row.getActorId()) : reporterName,
					row.getNote(), row.getAt());
		}).toList();
	}

	private static Person person(Reachable account) {
		return new Person(account.fullName(), account.phoneE164());
	}

	/** @return {@code null} for the first page */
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

	private Instant now() {
		return clock.instant().truncatedTo(ChronoUnit.MICROS);
	}

}
