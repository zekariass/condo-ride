package com.condoride.api.safety.application;

import java.time.Clock;
import java.time.Instant;
import java.time.format.DateTimeParseException;
import java.time.temporal.ChronoUnit;
import java.util.Collection;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;

import com.condoride.api.admin.application.AuditEntry;
import com.condoride.api.admin.application.AuditTrail;
import com.condoride.api.contact.application.ContactTypes.ReportedChat;
import com.condoride.api.contact.application.ReportedChats;
import com.condoride.api.identity.application.AccountDirectory;
import com.condoride.api.identity.application.AccountDirectory.Reachable;
import com.condoride.api.notification.application.Notice;
import com.condoride.api.notification.application.Notice.Target;
import com.condoride.api.notification.application.Notice.TargetKind;
import com.condoride.api.notification.application.NoticeType;
import com.condoride.api.notification.application.Notifier;
import com.condoride.api.platform.web.paging.CursorPage;
import com.condoride.api.platform.web.paging.Cursors;
import com.condoride.api.platform.web.problem.ApiException;
import com.condoride.api.platform.web.problem.ErrorCode;
import com.condoride.api.ride.application.LiveRides;
import com.condoride.api.ride.application.LiveViews.AdminRide;
import com.condoride.api.safety.application.DeskViews.Person;
import com.condoride.api.safety.application.DeskViews.Role;
import com.condoride.api.safety.application.SupportTypes.CaseContacts;
import com.condoride.api.safety.application.SupportTypes.Closing;
import com.condoride.api.safety.application.SupportTypes.Desk;
import com.condoride.api.safety.application.SupportTypes.Detail;
import com.condoride.api.safety.application.SupportTypes.Entry;
import com.condoride.api.safety.application.SupportTypes.Item;
import com.condoride.api.safety.application.SupportTypes.Outcome;
import com.condoride.api.safety.application.SupportTypes.Status;
import com.condoride.api.safety.application.SupportTypes.Summary;
import com.condoride.api.safety.application.SupportTypes.Topic;
import com.condoride.api.safety.infrastructure.SupportStore;
import com.condoride.api.safety.infrastructure.SupportStore.Counts;
import com.condoride.api.safety.infrastructure.SupportStore.Position;
import com.condoride.jooq.safety.tables.records.SupportCasesRecord;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Staff who answer users (technical design §15.2). Everybody passes the desks they work at; a case of another desk is
 * {@code NOT_FOUND}, so that a report of harassment is not read by everybody who answers questions about payments.
 */
@Service
public class SupportStaff {

	private static final String STAFF = "STAFF";

	private static final String TARGET = "SUPPORT_CASE";

	private final SupportStore cases;

	private final LiveRides rides;

	private final DeskTrips trips;

	private final ReportedChats chats;

	private final AccountDirectory accounts;

	private final Notifier notifier;

	private final AuditTrail audit;

	private final Clock clock;

	SupportStaff(SupportStore cases, LiveRides rides, DeskTrips trips, ReportedChats chats, AccountDirectory accounts,
			Notifier notifier, AuditTrail audit, Clock clock) {
		this.cases = cases;
		this.rides = rides;
		this.trips = trips;
		this.chats = chats;
		this.accounts = accounts;
		this.notifier = notifier;
		this.audit = audit;
		this.clock = clock;
	}

	public Summary summary(Set<Desk> desks) {
		Counts counts = cases.counts(topics(desks), Desk.SAFETY.topics());
		return new Summary(counts.waiting(), counts.waitingForSafety(), counts.oldestWaitingSince());
	}

	/** Who waits longest comes first; answered and closed ones: the latest first. */
	public CursorPage<Item> list(Set<Desk> desks, Status status, UUID assignedTo, String cursor, Integer limit) {
		int size = Cursors.limit(limit);
		List<SupportCasesRecord> rows = cases.page(status, topics(desks), assignedTo, position(cursor), size + 1);
		if (rows.size() <= size) {
			return CursorPage.last(items(rows));
		}
		List<SupportCasesRecord> page = rows.subList(0, size);
		SupportCasesRecord last = page.getLast();
		Instant at = status == Status.OPEN ? last.getWaitingSince() : last.getLastMessageAt();
		return new CursorPage<>(items(page), Cursors.encode(at.toString(), last.getId().toString()));
	}

	/** The case with this code, or the cases of accounts whose phone number ends like this. */
	public CursorPage<Item> search(Set<Desk> desks, String typed) {
		String code = typed.strip().toUpperCase(Locale.ROOT);
		return CursorPage.last(items(cases.search(code.startsWith("SC-") ? code : "SC-" + code,
				accounts.findByPhoneEnding(typed.strip()), topics(desks))));
	}

	public Detail get(Set<Desk> desks, UUID staffId, UUID id) {
		return detail(find(desks, id), staffId);
	}

	@Transactional
	public CaseContacts contacts(Set<Desk> desks, UUID staffId, UUID id) {
		SupportCasesRecord row = find(desks, id);
		boolean withDriver = row.getBookingId() != null;
		UUID driverId = withDriver ? ride(row).driver().id() : row.getUserId();
		Map<UUID, Reachable> people = accounts.reachable(Set.copyOf(List.of(row.getUserId(), driverId)));
		audit.record(AuditEntry.staff(staffId, "SUPPORT_CASE_CONTACTS_VIEWED", TARGET, id.toString()));
		return new CaseContacts(person(people.get(row.getUserId())), withDriver ? person(people.get(driverId)) : null);
	}

	/**
	 * What passenger and driver wrote to each other, for a report about somebody's safety only: of everybody on the ride
	 * when the driver reported it. A question about a payment opens nobody's chat.
	 */
	@Transactional
	public List<ReportedChat> chat(Set<Desk> desks, UUID staffId, UUID id) {
		SupportCasesRecord row = find(desks, id);
		if (Topic.valueOf(row.getTopic()).desk() != Desk.SAFETY || row.getRideId() == null) {
			throw new ApiException(ErrorCode.NOT_FOUND);
		}
		audit.record(AuditEntry.staff(staffId, "SUPPORT_CASE_CHAT_VIEWED", TARGET, id.toString()));
		return row.getBookingId() == null ? chats.ofRide(row.getRideId()) : chats.ofBooking(row.getBookingId());
	}

	/** Also from a colleague who has it. */
	@Transactional
	public Detail take(Set<Desk> desks, UUID staffId, UUID id) {
		SupportCasesRecord row = lockNotClosed(desks, id);
		if (!staffId.equals(row.getAssignedTo())) {
			audit.record(AuditEntry.staff(staffId, "SUPPORT_CASE_TAKEN", TARGET, id.toString())
				.before(row.getAssignedTo() == null ? null : Map.of("assignedTo", row.getAssignedTo())));
			cases.insertEntry(id, "TAKEN", STAFF, staffId, null, now());
			cases.update(row.setAssignedTo(staffId));
		}
		return detail(row, staffId);
	}

	/** The user gets a message. Whoever answers first takes care of the case. */
	@Transactional
	public Detail answer(Set<Desk> desks, UUID staffId, UUID id, String text) {
		SupportCasesRecord row = lockNotClosed(desks, id);
		Instant now = now();
		UUID entryId = cases.insertEntry(id, SupportCases.MESSAGE, STAFF, staffId, text.strip(), now);
		cases.update(row.setStatus(Status.ANSWERED.name())
			.setWaitingSince(null)
			.setLastMessageAt(now)
			.setAssignedTo(Objects.requireNonNullElse(row.getAssignedTo(), staffId)));
		// What was written stays with the case: it may be about people.
		audit.record(AuditEntry.staff(staffId, "SUPPORT_CASE_ANSWERED", TARGET, id.toString()));
		tell(row, NoticeType.SUPPORT_ANSWERED, entryId);
		return detail(row, staffId);
	}

	/** For colleagues only; also after closing. */
	@Transactional
	public Detail note(Set<Desk> desks, UUID staffId, UUID id, String text) {
		SupportCasesRecord row = find(desks, id);
		cases.insertEntry(id, "NOTE", STAFF, staffId, text.strip(), now());
		audit.record(AuditEntry.staff(staffId, "SUPPORT_CASE_NOTE_ADDED", TARGET, id.toString()));
		return detail(row, staffId);
	}

	/** Another topic, which may belong to the other desk: then somebody there has to take it. */
	@Transactional
	public void move(Set<Desk> desks, UUID staffId, UUID id, Topic topic) {
		SupportCasesRecord row = lockNotClosed(desks, id);
		Topic before = Topic.valueOf(row.getTopic());
		if (before == topic) {
			return;
		}
		cases.insertEntry(id, "MOVED", STAFF, staffId, topic.name(), now());
		if (before.desk() != topic.desk()) {
			row.setAssignedTo(null);
		}
		cases.update(row.setTopic(topic.name()));
		audit.record(AuditEntry.staff(staffId, "SUPPORT_CASE_MOVED", TARGET, id.toString())
			.before(Map.of("topic", before))
			.after(Map.of("topic", topic)));
	}

	/** The user is told that it is closed. The note says why, for colleagues. */
	@Transactional
	public Detail close(Set<Desk> desks, UUID staffId, UUID id, Closing closing) {
		SupportCasesRecord row = lockNotClosed(desks, id);
		Instant now = now();
		UUID entryId = cases.insertEntry(id, "CLOSED", STAFF, staffId, closing.note().strip(), now);
		cases.update(row.setStatus(Status.CLOSED.name())
			.setWaitingSince(null)
			.setOutcome(closing.outcome().name())
			.setClosedBy(staffId)
			.setClosedAt(now)
			.setAssignedTo(Objects.requireNonNullElse(row.getAssignedTo(), staffId)));
		audit.record(AuditEntry.staff(staffId, "SUPPORT_CASE_CLOSED", TARGET, id.toString())
			.after(Map.of("outcome", closing.outcome())));
		tell(row, NoticeType.SUPPORT_CLOSED, entryId);
		return detail(row, staffId);
	}

	// ------------------------------------------------------------------------------------------------ helpers

	private void tell(SupportCasesRecord row, NoticeType type, UUID entryId) {
		notifier.send(new Notice(type, row.getUserId(), Map.of("code", new Notice.Code(row.getCode())),
				new Target(TargetKind.SUPPORT_CASE, row.getId(), Map.of()), "support:" + entryId, null, null));
	}

	private SupportCasesRecord find(Set<Desk> desks, UUID id) {
		return visible(desks, cases.find(id).orElse(null));
	}

	private SupportCasesRecord lockNotClosed(Set<Desk> desks, UUID id) {
		SupportCasesRecord row = visible(desks, cases.lock(id).orElse(null));
		if (Status.CLOSED.name().equals(row.getStatus())) {
			throw new ApiException(ErrorCode.INVALID_STATE, "problem.support.isClosed");
		}
		return row;
	}

	private static SupportCasesRecord visible(Set<Desk> desks, SupportCasesRecord row) {
		if (row == null || !desks.contains(Topic.valueOf(row.getTopic()).desk())) {
			throw new ApiException(ErrorCode.NOT_FOUND);
		}
		return row;
	}

	private static Set<Topic> topics(Set<Desk> desks) {
		return desks.stream().flatMap(desk -> desk.topics().stream()).collect(Collectors.toSet());
	}

	private AdminRide ride(SupportCasesRecord row) {
		return row.getRideId() == null ? null : rides.findAll(Set.of(row.getRideId())).get(row.getRideId());
	}

	/** Same order. */
	private List<Item> items(List<SupportCasesRecord> rows) {
		Map<UUID, Reachable> reporters = accounts
			.reachable(rows.stream().map(SupportCasesRecord::getUserId).collect(Collectors.toSet()));
		Map<UUID, String> staff = staffNames(rows.stream().map(SupportCasesRecord::getAssignedTo).toList());
		return rows.stream().map(row -> {
			Topic topic = Topic.valueOf(row.getTopic());
			return new Item(row.getId(), row.getCode(), topic, topic.desk(), Status.valueOf(row.getStatus()),
					Role.valueOf(row.getUserRole()), reporters.get(row.getUserId()).fullName(), row.getCreatedAt(),
					row.getLastMessageAt(), row.getWaitingSince(),
					row.getAssignedTo() == null ? null : staff.get(row.getAssignedTo()),
					row.getOutcome() == null ? null : Outcome.valueOf(row.getOutcome()), row.getClosedAt());
		}).toList();
	}

	private Detail detail(SupportCasesRecord row, UUID staffId) {
		Item item = items(List.of(row)).getFirst();
		Reachable reporter = accounts.reachable(Set.of(row.getUserId())).get(row.getUserId());
		var entries = cases.entries(row.getId());
		Map<UUID, String> staff = staffNames(entries.stream()
			.filter(entry -> STAFF.equals(entry.getActorType()))
			.map(entry -> entry.getActorId())
			.toList());
		return new Detail(item, staffId.equals(row.getAssignedTo()), reporter.phoneMasked(), ride(row),
				trips.of(row.getBookingId()), entries.stream().map(entry -> {
					boolean byStaff = STAFF.equals(entry.getActorType());
					return new Entry(entry.getId(), entry.getType(), byStaff,
							byStaff ? staff.get(entry.getActorId()) : item.reporterName(), entry.getText(), entry.getAt());
				}).toList());
	}

	private Map<UUID, String> staffNames(Collection<UUID> ids) {
		return accounts.staffNames(ids.stream().filter(Objects::nonNull).collect(Collectors.toSet()));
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
